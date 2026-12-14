# Signal Trail 2.4 user manual

Signal Trail records Wi-Fi, 4G LTE, 5G NR and internet connectivity on Android 10 or later. Use an outdoor survey to record as you walk or an indoor survey to take measurements at positions on a floor plan.

- [Record an outdoor survey](#record-an-outdoor-survey)
- [Record an indoor survey](#record-an-indoor-survey)
- [Read the map and results](#read-the-map-and-results)
- [Export and protect your data](#export-and-protect-your-data)
- [Use optional online features](#use-optional-online-features)
- [Troubleshooting](#troubleshooting)

## Record an outdoor survey

1. Open **Map → + New** and create an outdoor survey. To continue an existing survey, use **Surveys**.
2. If you want to record with the screen locked or another app open, enable **Tools → Pocket mode** before starting. On Android versions that ask, allow notifications and keep the **Survey recording** notification channel enabled.
3. Tap **Start mapping** and grant precise location access when Android asks. Wait for a GPS fix, then walk the route. Signal Trail requests fixes about every three seconds and skips stale or inaccurate fixes. Each accepted point saves every available measurement.
4. Tap **Pause recording** when you're done. Tap **Resume mapping** to continue the same route. Leaving the app pauses an outdoor run by default. Android can interrupt a Pocket mode run, so check that recording is active when you return.

## Record an indoor survey

1. Open **Map → + New** and create an indoor survey. Choose a floor plan image before the first measurement, or use the blank grid. The floor plan locks after your first pin.
2. Stand at a known spot and tap that position on the plan. Signal Trail records one set of readings. Repeat at each spot you want to compare. Indoor surveys don't need GPS.
3. To take another measurement at an existing pin's exact position, hold the pin and release. Drag away to cancel. **Measure at plan center** saves a point in the center of the whole plan after confirmation.

## Read the map and results

- In **Map**, select Wi-Fi, 4G, 5G, Internet or Latency, then tap the parameter name to choose a layer. **Heat** groups readings at the current zoom. Tap a point to inspect it and use **Fit** to recenter and clear the highlight.
- In **Signals**, check the live readings. Tap a row with a map icon to switch the map to that measurement. The live view refreshes roughly every three seconds. Map layers control what you see, while each survey point saves all available readings.
- In **Results**, tap **Weak** or **Unknown** for a filtered list, or **Readings** for the full list. Open a point and tap **Show on map** to find it. For example, select **4G → RSRQ**, then open a weak point to see where LTE signal quality dropped.
- Use **Compare** to view two surveys side by side. Check the sample counts next to each median, especially when comparing different handsets or routes.

## Export and protect your data

1. Pause the survey and select **Results → Export**.
2. For outdoor surveys, choose CSV for a spreadsheet or GeoJSON for a mapping tool. Both include exact coordinates and timestamps. If you enter a trim count, that many points are removed from each end of the exported route. Review the export before sharing it because remaining points can still identify a location.
3. For indoor surveys, export CSV. Coordinates are fractions of the plan width and height measured from the top left. The export omits the floor plan image and GPS coordinates.

Exports include the full survey apart from any requested route trimming, regardless of Results filters. Surveys and floor plans are stored privately on the device. Export important data before uninstalling. A CSV or GeoJSON export is a copy of the readings and does not include app settings or the floor plan.

## Use optional online features

- **Map → Streets** loads OpenStreetMap tiles when enabled. On an outdoor point, **Maps** or **Street View** passes that point's coordinates to an external app or browser.
- **Tools → Latency check** enables periodic HTTPS checks on validated connections. Use the **Latency** map layer to see saved results.
- **Tools → Run a speed check** estimates throughput with a download and a synthetic upload. It asks before each run and uses mobile data if that's the active connection.
- You can record with the offline map grid and the optional online features turned off. See **Tools → How it works & privacy** for the destinations and data use.

## Troubleshooting

| Symptom | What to check |
| --- | --- |
| The outdoor map has no points | Grant precise location, verify recording is active, and move somewhere with a clearer view of the sky. A blue **Locate me** preview doesn't save points. |
| Recording stops when the screen locks | Enable **Pocket mode**, allow notifications, and check that the **Survey recording** channel is on. Reopen the app to check whether Android interrupted the run. |
| A signal value is blank or marked **Unknown** | The handset or network may not report that measurement. Check **Signals** for live availability or try another layer. |
| Wi-Fi link speed looks higher than the speed check | Link speed is the Wi-Fi connection rate. The speed check estimates throughput to an internet endpoint. |

See the [README](../README.md) for the full measurement reference, build instructions and compatibility notes.
