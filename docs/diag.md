# Phone control diagnostics

How to repeat: README "Drive the tools without a model". Watch `adb logcat -s MaxTool MaxDiag`, or Settings › Diagnostics in debug and staging builds.

## Baseline, 0.5.0 code, 2026-12-20
Android 17 **emulator** (no real phone was connected). Tools were driven by `ToolReceiver`, without the model.

| Where | Action | Result |
|---|---|---|
| Max OS itself | `type_text`, `scroll`, `tap` | **Blocked**: "Max OS safety settings can't be changed by voice." `go` and `open_app` work. |
| Settings | `scroll` down, up | Works (`ACTION_SCROLL_DOWN/UP`) |
| Chrome | tap address bar, `type_text` + submit | Works (`SET_TEXT`, `IME_ENTER`) |
| YouTube | `read_screen` | **Empty.** The noise filter dropped every view under an id containing `status_bar`, and YouTube wraps its whole app in `slim_status_bar_player_container`. Search can't be found. |
| Gmail compose, To | `type_text` target "To" | **Fails**: matches the label, "That isn't a text field." |
| Gmail compose, Subject | `type_text` | Works |
| Gmail compose, Body | `type_text` | **Wrong**: the placeholder was kept, "Compose emailbody text" |
| Permission dialogs over an app | `open_app` | Says the app "didn't come to the front", without saying why |

**Conclusion: the phone side fails.** It also explains the report "only has navigation access": a session started from the Max screen gets typing, scrolling and tapping refused there while navigation works, so the model concluded that navigation is all it has.
