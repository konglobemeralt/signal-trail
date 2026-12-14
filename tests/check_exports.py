"""Run with python3 tests/check_exports.py [compiled-classes-directory] and JDK 17."""

import csv
import json
from pathlib import Path
import subprocess
import sys
import tempfile


expected = {
    'wifi_rssi_dbm': -65, 'wifi_frequency_mhz': 5180, 'wifi_channel': 36, 'wifi_standard': 6,
    'wifi_link_mbps': 866, 'wifi_tx_mbps': 721, 'wifi_rx_mbps': 962,
    'wifi_max_tx_mbps': 1201, 'wifi_max_rx_mbps': 2402,
    'lte_rsrp_dbm': -93, 'lte_rssi_dbm': -77, 'lte_rsrq_db': -10, 'lte_rssnr_db': 0,
    'lte_cqi': 0, 'lte_cqi_table': 1, 'lte_timing_advance': 0,
    'nr_ss_rsrp_dbm': -91, 'nr_ss_rsrq_db': -11, 'nr_ss_sinr_db': 0,
    'nr_csi_rsrp_dbm': -97, 'nr_csi_rsrq_db': -13, 'nr_csi_sinr_db': -2,
    'nr_csi_cqi_table': 2, 'nr_timing_advance_us': 0,
}


def rows(path):
    with path.open(encoding='utf-8', newline='') as stream:
        reader = csv.DictReader(stream, strict=True)
        assert len(reader.fieldnames) == len(set(reader.fieldnames))
        records = list(reader)
        assert all(None not in row and None not in row.values() for row in records)
        return records


def invalid_number(value):
    raise ValueError(f'Invalid JSON number {value}')


def features(path):
    geo = json.loads(path.read_text(encoding='utf-8'), parse_constant=invalid_number)
    assert geo['type'] == 'FeatureCollection'
    assert all(feature['type'] == 'Feature' for feature in geo['features'])
    return geo['features']


def verify(folder):
    route = rows(folder / 'route0.csv')
    geo = features(folder / 'route0.geojson')
    floor = rows(folder / 'floor.csv')
    assert len(route) == len(geo) == len(floor) == 4
    assert rows(folder / 'route1.csv') == route[1:-1]
    assert features(folder / 'route1.geojson') == geo[1:-1]
    for i, feature in enumerate(geo):
        props = feature['properties']
        assert props['time_ms'] == 1700000000000 + i * 3000
        assert set(route[i]) == set(props) | {'latitude', 'longitude'}
        assert set(floor[i]) == (set(props) - {'accuracy_m'}) | {'x_fraction', 'y_fraction'}
        for key, value in props.items():
            assert route[i][key] == ('' if value is None else str(value)), key
            if key != 'accuracy_m':
                assert floor[i][key] == route[i][key], key
    missing, fresh, stale, unlocated = [feature['properties'] for feature in geo]
    for key, value in expected.items():
        assert missing[key] is None
        assert fresh[key] == value, key
        assert stale[key] == (value if key.startswith('wifi_') else None), key
    assert missing['https_state'] == 'Untested' and missing['cell_age_ms'] is None
    assert fresh['https_state'] == 'OK' and fresh['https_ms'] == 0
    assert stale['https_state'] == 'Failed' and stale['https_ms'] is None
    assert fresh['wifi_state'] == 'Connected, "test"\nÅ'
    assert geo[1]['geometry'] == {'type': 'Point', 'coordinates': [12.92, 57.78]}
    assert route[1]['latitude'] == '57.78' and route[1]['longitude'] == '12.92'
    assert floor[1]['x_fraction'] == '0.25' and floor[1]['y_fraction'] == '0.75'
    assert geo[3]['geometry'] is None and unlocated['accuracy_m'] is None
    assert unlocated['wifi_rssi_dbm'] == -80
    assert route[3]['latitude'] == route[3]['longitude'] == ''
    assert floor[3]['x_fraction'] == floor[3]['y_fraction'] == ''


def main(folder):
    if len(sys.argv) > 1:
        classes = sys.argv[1]
    else:
        tests = Path(__file__).resolve().parent
        src = tests.parent / 'app/src/main/java/io/signaltrail'
        classes = folder
        subprocess.run(['javac', '-encoding', 'UTF-8', '-d', classes, tests / 'ExportFixtures.java',
                        src / 'Survey.java', src / 'Sample.java', src / 'Metric.java'], check=True)
    subprocess.run(['java', '-ea', '-cp', classes, 'io.signaltrail.ExportFixtures', folder], check=True)
    verify(folder)
    print(f'CSV and GeoJSON match for {len(expected)} metrics. Trim and indoor privacy passed.')


if __name__ == '__main__':
    with tempfile.TemporaryDirectory() as output:
        main(Path(output))
