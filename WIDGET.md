# Piru + for Android

This unofficial fork adds two Android home screen widgets. [Widget source](https://github.com/javipus/piru/tree/widget) · [Build status](https://github.com/javipus/piru/actions/workflows/widget.yml) · [Signed releases](https://github.com/javipus/piru/releases)

## Daily checklist

Install the latest signed build over the existing Piru + app. Open Piru +, then long-press an empty area of the home screen and choose Widgets → Piru + → Daily checklist. Remove the old shortcut if you no longer want it. The checklist reads the current journal's My Meds list and shows the same time groups and individual as-needed entries. If the launcher still shows an error after updating, remove the broken widget and add Daily checklist again. There are no setup fields.

When the list needs more space, tap the page number to cycle through the rows or resize the widget. Changing pages never logs anything. Other stays visible on every page.

- **One tap saves immediately.** Check the displayed time and group in Piru before using a shortcut for the first time. Piru uses the current time and saved amounts. Within a group, Piru selects remaining meds due within the next hour or overdue. When none qualify, it selects all remaining meds in that group. Completed groups cannot be logged again here. Correct mistakes in the journal.
- **As needed** shows a count for the journal day. A fresh tap can record another entry until a configured daily limit is reached. A checkmark records what was logged and does not indicate whether another dose is appropriate.
- **Interaction checks.** Starting with android-v1.18, direct checklist taps record saved groups and as-needed entries without checking for interactions, including new ones. **Other** opens Quick Log search with the usual in-app checks.
- **Refresh** follows Piru’s Day Starts At setting. Android may defer background updates. A stale action refreshes the list instead of saving. If the widget shows **Status unknown**, tap **Refresh** to reload the journal without logging another dose.
- **Privacy**. The launcher can see visible labels and times. App Lock and Hide Details suppress the list. Remove the widget if the launcher should never see medication information.

## Original Quick Log shortcut

1. Back up your journal and save the passphrase. Download `Piru-plus.apk` from a completed release. The fork uses `glass.kagerou.piru.widgetfork`, so it installs alongside Piru and starts with its own local storage. Keep the official app until you have verified your data.
2. Open Piru + once. On the home screen, long-press an empty area, choose Widgets, and add Quick Log from Piru +.
3. Leave both fields blank for a generic button. To prefill Quick Log, choose Substance or Routine and enter its exact name. A routine can include multiple items with their saved amounts and routes. Use a separate widget for each preset.
4. An optional label is visible to anyone who can see your home screen. Without a label the widget just says Quick Log. The target name is stored in app-private preferences and passed to the app through an Android intent. It is separate from the encrypted journal and does not sync. Remove the widget to clear its preferences.
5. Tap the widget and review the selection before saving. A tap alone does not log a dose. If a target is missing or renamed, reconfigure the widget and re-enter its name and label.

Before relying on the fork, try opening two different widgets with the app closed and already open. Check that Cancel leaves the journal unchanged, that app lock still works, and that saving a test entry creates exactly one entry. Test with an empty journal before connecting sync. Avoid duplicate reminders when both apps are installed.

## Updates

The [release workflow](.github/workflows/widget.yml) on main checks daily at 07:23 UTC for the newest stable upstream Android release. It can also be started manually. It merges the tag into a temporary copy of widget, builds an ARM64 APK on macOS, checks its package and widget declaration, and signs it in a separate Linux job. The local branch may include upstream changes newer than the first release tag. Each release links to the exact source that was built.

Merge conflicts, workflow changes, a concurrent branch update or build and signing errors stop automatic promotion. Review the run log before resolving conflicts on widget. If publication fails after the branch advances, run the workflow again. GitHub may pause scheduled workflows after prolonged inactivity.

The signing certificate SHA-256 fingerprint is
`96:B4:5D:97:6F:2C:2D:9F:59:5C:EB:7D:18:8A:43:53:E1:FF:3B:3F:17:3F:3E:13:92:F8:B9:63:CD:0C:37:D1`.
The signing key lives in the repository secret PIRU_WIDGET_P12. Losing that secret prevents in-place updates. Keep workflow write access restricted to trusted maintainers. The separate upstream Android APK workflow uses a disposable key and cannot provide updates for this fork.

The custom relay proposal is on a separate branch. These builds use the upstream sync behavior until the feature reaches an upstream release.
