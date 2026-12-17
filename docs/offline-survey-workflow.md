# Take a survey from phone to map or PDF

1. Pause recording in Signal Trail. Open **Results → Export** and save an outdoor CSV or GeoJSON file. Keep the original file private. It may contain precise locations and timestamps.
2. Open [connectivityMap 5.2](https://github.com/konglobemeralt/connectivityMap/releases/tag/v5.2) offline. Select **Import CSV / GeoJSON** and choose the file. Select the radio to inspect. Use Engineer and Wi-Fi RSSI for Wi-Fi measurements. Missing values are gaps.
3. For an A4 report, open the export in [Signal Trail Desktop](https://github.com/konglobemeralt/signal-trail-desktop) on Ubuntu. Check the survey and trim the route before exporting a PDF. Review the report before sharing.

Indoor CSV uses floor coordinates. Use Desktop for indoor surveys. The map requires geographic coordinates.

This guide accompanies the existing 2.4 debug build (version code 6). No app update is required.
