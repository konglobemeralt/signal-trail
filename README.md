# Signal Trail 2.4

Signal Trail is an independent Android 10+ connectivity survey app. This test APK is debug-signed. Install it over the supplied 1.0 or 2.x build to retain your surveys. Back up important measurements with **Export** first. Uninstalling clears private surveys and floor plans. The database upgrade keeps existing points, which have blanks for fields that earlier versions did not collect.

**[Read the user manual](docs/user-manual.md)** for step-by-step instructions on outdoor and indoor surveys, reviewing results, and exporting data.

![Signal Trail 2.4 screens showing the Map, Signals, Results, and Tools tabs](docs/app-screens.jpg)

*Signal Trail 2.4 interface renders with simulated survey measurements.*

## Getting started

1. **Map** opens the selected survey. Choose **+ New** for a separate outdoor or indoor survey. Choose **Surveys** to reopen one. Android may show a location prompt when starting an outdoor survey.
2. **Signals** shows a live snapshot about every three seconds. Tap a value in the map header to open that radio directly. Tap a row with a map icon to switch the map to that parameter. Live values are temporary. Each recorded GPS point or indoor pin saves every available measurement, regardless of the visible map layer.
3. **Results** shows the distribution of the selected parameter at individual survey points. Tap a count such as **Weak** or **Unknown** for a filtered list, or **Readings** for the full list. Open a point and choose **Show on map** to find it within Signal Trail. **Fit** clears the highlight. On a saved outdoor point, **Copy coordinates** puts only latitude and longitude on the system clipboard and keeps the point open. **Compare** places two surveys side by side and shows how many observations contributed to each median.
4. **Tools** holds Pocket mode, optional latency checks, the speed test, privacy help and survey management. Enable recording options before starting. The Pause button stays available across all four sections during an outdoor run.

## Survey workflow

- Outdoors, tap **Start mapping** and grant precise location access. Walk while GPS is available. The location service requests a fix every three seconds. It skips malformed positions, fixes older than ten seconds and fixes with an uncertainty above 30 m. **Pause recording** stops the GPS service. **Resume mapping** continues the selected survey. Leaving the app pauses the run by default.
- Enable **Pocket mode** before starting to allow screen-off recording. Allow notifications and keep the Survey recording notification channel enabled to access Pause while locked. The app checks these settings on startup and as GPS reports arrive. Android can interrupt a foreground service and the app does not restart recording after process death.
- Indoors, choose a floor plan image before your first point or use a blank grid. Tap your position to save a measurement. Hold a pin and release to record another measurement at that exact position. Drag to cancel the hold. **Measure at plan center** asks for confirmation because the center of the whole plan may be outside the current view. The plan locks after your first pin. GPS is unnecessary.
- Switch between Wi-Fi, 4G, 5G, Internet and Latency. Tap the parameter name below a radio tab to choose a measurement. The counts show how many points supplied a value. The expand button beside it hides the header for a larger map. Tap it again or press Back to restore the header.
- Pinch or use the plus and minus buttons to zoom. At the initial fit, a vertical swipe scrolls the page. Zoom in to pan freely. **Fit** recenters the survey. **Heat** groups points into cells at the current zoom. The color uses the lower median of known categories. Cell counts include unknowns. Tap the same cell repeatedly to inspect its readings.

## Measurement reference

The log has 24 radio fields plus timestamps, position, connection status, mobile report age and HTTPS results. Hardware, Android version, network configuration and carrier reporting determine which measurements are available. The phone can report both LTE and NR at one point. A missing value appears as a dash on screen, an empty cell in CSV and null in GeoJSON. Zero is retained for fields where it is meaningful, such as CQI or SINR.

| Radio | Saved fields | Available map layers |
| --- | --- | --- |
| Connected Wi-Fi | RSSI, frequency, channel, standard, link rate, TX, RX, maximum supported TX and RX | RSSI, link rate, TX and RX |
| 4G LTE | RSRP, RSSI, RSRQ, RSSNR, CQI, CQI table index and timing advance index | RSRP, RSSI, RSRQ, RSSNR and CQI |
| 5G NR | SS-RSRP, SS-RSRQ, SS-SINR, CSI-RSRP, CSI-RSRQ, CSI-SINR, CSI CQI table index and timing advance in µs | All six SS and CSI power, quality and SINR readings |

- RSSI and RSRP are power readings in dBm. RSRQ, RSSNR and SINR are in dB. The map header always shows Wi-Fi RSSI, LTE RSRP and NR SS-RSRP. Android has no separate 5G RSSI field. The NR CSI CQI table index identifies a table, not a CQI measurement.
- Wi-Fi rates are link speeds in Mbps. Measured internet throughput can be lower. The standard is exported as an Android code, including 1 for legacy, 4 for 802.11n, 5 for 802.11ac, 6 for 802.11ax, 7 for 802.11ad and 8 for 802.11be. Frequency is in MHz. The app derives a channel only for frequencies it recognizes.
- Wi-Fi standard and maximum rates require Android 11+, CQI table indices require Android 12+, and NR timing advance requires Android 14+. Mobile data uses the active data SIM on Android 11+ and the default data SIM on Android 10. The app uses one report per technology. On Android 11+ it excludes known mobile reports older than ten seconds. Android 10 does not expose report age. Wi-Fi can be cached.
- Map bands are approximate guides. Strong Wi-Fi starts at −60 dBm and fair at −75. For LTE RSRP and NR SS-RSRP the default thresholds are −95 and −105 dBm. Results shows the selected layer’s thresholds. Unknown readings remain separate from weak readings.
- Internet uses Android validation of the default network, which can include a VPN. Per-transport status appears when available. Reports count observations rather than area or duration. Drop counts are transitions directly from validated to offline within ten seconds. GPS distances include drift and skip gaps longer than ten seconds.

## Export and storage

Pause recording, then choose **Results → Export**. Outdoor CSV and GeoJSON contain all signal fields with exact GPS coordinates and Unix timestamps in milliseconds. Use the trim count to remove an equal number of recorded points from each end of the exported route. Trimming leaves the local survey unchanged and does not guarantee anonymity. Indoor CSV uses fractions of the plan width and height from the top left. It omits the image and GPS coordinates. A quality filter in Results affects inspection only. Export includes the complete survey apart from any requested trimming.

Surveys stay in the app’s private SQLite database. A previously saved version 1 binary trail imports once into a separate survey. Damaged records are skipped where possible. If damage is detected, the original private file is retained until that survey is deleted. This is best-effort recovery because version 1 has no checksums. Deleting a survey leaves independent exports intact.

## Streets and Street View

- In an empty outdoor survey, tap **Streets → Browse** to pan and zoom an OpenStreetMap street map without granting location permission. Use **Locate me** to center on one recent fix. A blue dot is a temporary preview, not a saved measurement. It does not update as you walk. Tap **Fit** to recenter or **Update my location** to request a new fix. Streets turns off when you switch surveys.
- A preview accepts approximate location, checks for a recent fix (up to 30 seconds old) and waits up to 25 seconds. You can cancel it. A recorded survey still requires precise location. The first recorded point replaces the preview. Streets works over existing routes too.
- Tap an outdoor point or choose one under **Readings**. **Maps** opens a Google Maps pin and **Street View** requests nearby panoramic imagery. These external links pass the selected coordinates to Google Maps or a browser, without the trail, timestamps or signal data. No separate API key is needed. Imagery may be unavailable or offset. Leaving Signal Trail pauses recording unless Pocket mode is enabled. Indoor floor-plan pins have no geographic links.

## Design and licenses

Signal Trail is an independent app. The visual design takes inspiration from the public [RISE AstaZero website](https://astazero.ri.se/). It uses the site’s deep blue (#0E4E65), turquoise (#009CA6) and pale green (#EBF5F0) with an original track symbol.

Lato Regular, Montserrat Bold and Roboto Mono Medium are bundled locally. Lato came from Google Fonts in its original form. The other two were generated as static font instances from their Google Fonts variable files with fontTools. All three are distributed under SIL OFL 1.1. Copyright and license files are in `app/src/main/res/raw` and packaged in the APK.

## Optional network use

No account, telemetry or remote survey storage. The offline grid and passive measurements work without app-initiated internet requests. Online features disclose their destinations in the app.

- Streets requests visible raster tiles from tile.openstreetmap.org. © OpenStreetMap contributors, https://www.openstreetmap.org/copyright. IP address and map area are visible to the provider. The app caches tiles.
- Latency requests an HTTPS 204 response from connectivitycheck.gstatic.com on a validated connection at most every 30 seconds outdoors or per indoor pin. Timing includes setup. A slow test can skip a GPS fix. Green is up to 200 ms, amber through 600 ms, red slower or failed.
- Speed check asks permission each run for three small requests, a 2 MB download and 512 KB synthetic upload to speed.cloudflare.com plus overhead. Results are transient estimates. Request failures do not measure packet loss. These checks consume data and expose the IP address to their endpoints. No GPS positions are sent to the test servers.

## Build and verification

Use JDK 17, Android SDK 35 and Gradle 8.9 with Android Gradle Plugin 8.7.3. Open this folder in Android Studio or run `./gradlew :app:assembleDebug :app:testDebugUnitTest` (`gradlew.bat` on Windows). The Gradle wrapper pins and verifies the 8.9 distribution. A self-built debug APK will use your own signing key and cannot directly replace the supplied APK. The signing key is not distributed.

The supplied APK was built with ECJ, AAPT2, D8, zipalign and apksigner. Robolectric tests were run using a standalone JUnit runner. The Gradle workflow was not exercised here. For additional standalone assertions, compile the Java files under tests with the matching main sources and Android SDK jar, then run io.signaltrail.Check, io.signaltrail.LegacyCheck and io.signaltrail.MapCheck with assertions enabled (-ea).

Run `python3 tests/check_exports.py` with a JDK and Python 3 to compare the 24 radio fields in real CSV and GeoJSON output from deterministic fixtures.

Before field use verify real SIM and Wi-Fi readings, connection handovers, GPS quality, screen-off operation and the optional external endpoints on your phone. Demo screenshots use synthetic data.

### Outdoor driving mode

Open an outdoor survey, then **Tools → Driving mode** while parked. Start or resume recording with the large button. The live preview samples approximately every three seconds, including while paused. The two strips show the last minute since opening this view, with newer samples on the right. Height and colour indicate Unknown, Weak, Fair and Good in increasing order. Gaps indicate absent previews. GPS and dated mobile readings older than ten seconds trigger warnings. Select Daylight or Dark mode to override the initial system preference for this screen.

While paused, **Change signal limits** applies to LTE RSRP and NR SS-RSRP across the app. Defaults are Good ≥ −95 dBm, Fair ≥ −105 dBm and Weak below −105 dBm. Missing and expired readings remain Unknown. These local preferences do not change exported measurements. Coverage counts Fair or Good among known samples, independently per radio. Weakest locations refer to observed points. GPS distance sums adjacent fixes at most ten seconds apart with accuracy within 30 m.

**Open in connectivityMap** asks before exporting the full survey including locations and times. It grants read access to a private CSV snapshot via ACTION_VIEW only to se.astazero.connectivitymap.local. New opens expire after one hour. Android schedules private snapshot deletion after one hour. Power saving can delay deletion and reboot clears alarms. Startup and later handoffs also sweep expired files. Failed or cancelled launches discard the snapshot immediately. The receiving app can retain a copy. If the receiver is unavailable, choose Save CSV for manual import. Use the existing Export flow to trim sensitive endpoints first.
