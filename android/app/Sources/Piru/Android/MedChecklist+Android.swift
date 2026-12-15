import CryptoKit
import Foundation
import SkipBridge
import SkipFuse
import SwiftData

/// The launcher holds a snapshot. Every write resolves a new snapshot on the main actor.
@MainActor
enum AndroidChecklist {
    private struct Row: Encodable {
        let title: String
        let detail: String
        let token: String
        let done: Bool
        let due: Bool
        let prn: Bool
    }

    private struct Page: Encodable {
        let rows: [Row]
        let boundary: Int
        let notice: String
        let request: String
    }

    private static var searchUntil = Date.distantPast
    static func requestSearch() { searchUntil = Date.now.addingTimeInterval(10) }
    static func takeSearch() -> Bool {
        defer { searchUntil = .distantPast }
        return Date.now < searchUntil
    }

    private static var bridge: AnyDynamicObject? {
        try? AnyDynamicObject(forStaticsOfClassName: "piru.module.AndroidPlatform")
    }

    static func refresh() {
        guard PiruAndroidLaunch.finishedLaunching, (try? bridge?.hasChecklist() as Bool?) == true else { return }
        render("", request: "")
    }

    static func receive(_ input: String) async {
        let parts = input.components(separatedBy: "|")
        guard parts.count == 2 else { return }
        guard case .success = AndroidResources.copiedURL(for: AndroidResources.catalogFile) else {
            send([], "open", parts[0])
            return
        }
        await PiruAndroidLaunch.finishLaunching()
        render(parts[1], request: parts[0])
    }

    private static func send(_ rows: [Row], _ notice: String, _ request: String) {
        let page = Page(rows: rows, boundary: Calendar.sessionDayBoundaryHour, notice: notice, request: request)
        guard let data = try? JSONEncoder().encode(page) else { return }
        let payload = String(decoding: data, as: UTF8.self)
        _ = try? bridge?.publishChecklist(payload) as Bool?
    }

    private static func render(_ tap: String, request: String) {
        guard !AppLockStore.shared.isEnabled, !AppLockStore.shared.isLocked,
              !PrivacySettings.hidesDetails(), PrivacySettings.lens() == .real,
              ProfileDirectory.shared.showsSyncedOwnerJournal,
              !StoreLaunchState.shared.sealedUntilUnlock, !StoreLaunchState.shared.storeUnavailable
        else {
            send([], "locked", request)
            return
        }
        let context = PiruAndroidLaunch.activeContainer.mainContext
        do {
            let now = Date.now
            let calendar = Calendar.current
            let boundary = Calendar.sessionDayBoundaryHour
            let day = calendar.journalDay(for: now, boundaryHour: boundary)
            let cutoff = now.addingTimeInterval(-72 * 3600)
            let recent = try context.fetch(FetchDescriptor<DoseEntry>(
                predicate: #Predicate<DoseEntry> { $0.timestamp >= cutoff },
                sortBy: [SortDescriptor(\DoseEntry.timestamp, order: .reverse)],
            ))
            let items = try context.fetch(FetchDescriptor<DailyDoseItem>(sortBy: [SortDescriptor(\DailyDoseItem.sortOrder)]))
            let content = QuickLogContentModel()
            content.rebuildEntryDerived(allEntries: recent, dailyDoseItems: items)
            let today = content.cachedTodayEntries
            var rows: [Row] = []
            for group in content.cachedDailyGroups {
                let prn = group.id.hasPrefix("prn-")
                let done = group.remaining.isEmpty
                let targets = group.toStage.compactMap { snapshot in
                    items.first { DailyMedSnapshot($0) == snapshot }
                }
                let slots = targets.map { slot($0, group: group.id, today: today) }
                let count = group.items.count
                let taken = count - group.remaining.count
                let occurrences = targets.first.map { content.takenToday($0) } ?? 0
                var title = group.title
                if prn {
                    if occurrences > 0 { title += " ×\(occurrences)" }
                } else if count > 1 {
                    title += taken == 0 ? " · \(count)" : " · \(taken)/\(count)"
                }
                let times = Set(slots.compactMap { $0 }).sorted()
                let detail = done ? "" : times.map { MedTimeGroup.clockText($0) }.joined(separator: ", ")
                let key = token(group, day: day, slots: slots, entries: today, count: occurrences)
                rows.append(Row(title: title, detail: detail, token: done ? "" : key, done: done, due: group.isDue, prn: prn))
                guard !done, !tap.isEmpty, key == tap else { continue }
                guard targets.count == group.toStage.count, !targets.isEmpty,
                      Set(targets.map(\.persistentModelID)).count == targets.count,
                      zip(targets, slots).allSatisfy({ $0.0.reminderTimesMinutes.isEmpty || $0.0.isAsNeeded || $0.1 != nil }),
                      Date.now.timeIntervalSince(now) < 8,
                      calendar.journalDay(for: .now, boundaryHour: boundary) == day
                else { send([], "open", request); return }
                let warnings = InteractionChecker.checkBatch(targets.map(\.substance), against: InteractionChecker.activeEntries(from: recent))
                guard warnings.admitted(.notable).isEmpty else {
                    send([], "review", request)
                    return
                }
                let colors = try context.fetch(FetchDescriptor<SubstanceColor>())
                var batch: [(entry: DoseEntry, substance: Substance?)] = []
                for (item, minutes) in zip(targets, slots) {
                    let entry = DoseEntry.medication(item, at: now, slotMinutes: minutes)
                    let match = SubstanceLibrary.lookup(item.substance).flatMap {
                        $0.name.lowercased() == item.substance.lowercased() ? $0 : nil
                    }
                    batch.append((entry, match))
                }
                DoseLogService.shared.logBatch(batch, colors: colors, in: context, fromThisScreen: false)
                try PiruAndroidLaunch.activeContainer.flush()
                render("", request: request)
                return
            }
            send(rows, tap.isEmpty ? "" : "changed", request)
        } catch {
            send([], "open", request)
        }
    }

    /// Attribute even an early log to its own time-of-day group.
    private static func slot(_ item: DailyDoseItem, group: String, today: [DoseEntry]) -> Int? {
        guard !item.isAsNeeded else { return nil }
        let doses = today.filter { AdherenceCalculator.entryMatches(entry: $0, item: item) }.map { entry in
            let parts = Calendar.current.dateComponents([.hour, .minute], from: entry.timestamp)
            return (minutes: (parts.hour ?? 0) * 60 + (parts.minute ?? 0), slot: entry.medSlotMinutes)
        }
        let times = item.reminderTimesMinutes
        guard !times.isEmpty else { return nil }
        let taken = ToleranceStore.takenSlots(times, doses: doses)
        return times.sorted().first { MedTimeGroup.group(forMinutes: $0).slug == group && !taken.contains($0) }
    }

    /// Hash the intended action and matching journal entries. Replaying a PendingIntent
    /// after a write, sync, schedule change or day rollover cannot log another dose.
    private static func token(_ group: DailyCategoryGroup, day: Date, slots: [Int?], entries: [DoseEntry], count: Int) -> String {
        var fields = [ProfileScope.currentID.uuidString, String(day.timeIntervalSince1970), group.id, group.title, String(count)]
        for med in group.toStage {
            fields += [med.identityKey, med.substance, med.productName ?? "", med.saltForm ?? "",
                       med.route.rawValue, String(describing: med.amount), med.unit, String(med.sortOrder)]
        }
        fields += slots.map { String($0 ?? -1) }
        fields += entries.filter { entry in
            group.items.contains { $0.substance == entry.substance || $0.identityKey == entry.identityKey }
        }.map { $0.id.uuidString }.sorted()
        let bytes = fields.map { "\($0.utf8.count):\($0)" }.joined()
        return Data(SHA256.hash(data: Data(bytes.utf8))).base64URLEncoded
    }
}
