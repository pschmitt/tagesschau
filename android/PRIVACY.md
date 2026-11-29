# tagesschau Android app privacy policy

**Effective date:** 2026-11-29

This policy describes the Android app (`dev.pschmitt.tagesschau`). The app has no advertising,
analytics, or user accounts. Playback, download, and server settings are stored on the device.

## Optional crash reports

Crash reporting is enabled by default and can be disabled in **Settings → About → Send crash
reports**. When enabled, the app sends crash stack traces, app version, and basic Android/device
details to the developer's Sentry project in the EU. Before sending, the app removes exception
messages, request and user data, device names and IDs, stack-frame source snippets,
local-variable/register values, thread names, custom event fields, breadcrumbs, screenshots, and
view hierarchies. Stack frames retain code locations and exception types for diagnosis. This
prevents streamed URLs, server addresses, and user-entered text from being included in the report.
Sentry may process the network address used to submit a report and derive coarse location, such as
city or country, even though raw IP address storage is disabled for the project.

## Contact

Questions or privacy concerns can be reported through the
[GitHub issue tracker](https://github.com/pschmitt/tagesschau/issues).
