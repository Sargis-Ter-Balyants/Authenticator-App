"""Validate the AGP merged manifest before packaging AuthVault."""
import sys
import xml.etree.ElementTree as ET
from pathlib import Path

root = ET.parse(sys.argv[1]).getroot()
a = '{http://schemas.android.com/apk/res/android}'
app = root.find('application')
errors = []
for attribute, expected in [('allowBackup', 'false'), ('usesCleartextTraffic', 'false'),
                            ('dataExtractionRules', '@xml/extraction_rules'), ('fullBackupContent', '@xml/backup_rules')]:
    if app.get(a + attribute) != expected:
        errors.append(attribute)
metadata = {node.get(a + 'name'): node.get(a + 'value') for node in app.findall('meta-data')}
if metadata.get('com.google.android.gms.ads.DELAY_APP_MEASUREMENT_INIT') != 'true':
    errors.append('ad measurement initialization must be delayed')
if any(node.get(a + 'name') == 'com.google.android.gms.ads.MobileAdsInitProvider' for node in app.findall('provider')):
    errors.append('automatic ad initialization is enabled')

resources = Path(__file__).resolve().parents[1] / 'app/src/main/res/xml'
domains = {'root', 'file', 'database', 'sharedpref', 'external',
           'device_root', 'device_file', 'device_database', 'device_sharedpref'}
legacy = ET.parse(resources / 'backup_rules.xml').getroot()
modern = ET.parse(resources / 'extraction_rules.xml').getroot()
for label, rules in [('legacy backup', legacy), ('cloud backup', modern.find('cloud-backup')),
                     ('device transfer', modern.find('device-transfer'))]:
    exclusions = set() if rules is None else {node.get('domain') for node in rules.findall('exclude') if node.get('path') == '.'}
    if not domains.issubset(exclusions):
        errors.append(label + ' is missing full-domain exclusions for ' + ', '.join(sorted(domains - exclusions)))
allowed = {'CAMERA', 'INTERNET', 'ACCESS_NETWORK_STATE', 'USE_BIOMETRIC', 'USE_FINGERPRINT',
           'HIDE_OVERLAY_WINDOWS', 'WAKE_LOCK', 'FOREGROUND_SERVICE', 'RECEIVE_BOOT_COMPLETED',
           'POST_NOTIFICATIONS', 'ACCESS_ADSERVICES_ATTRIBUTION', 'ACCESS_ADSERVICES_TOPICS'}
for node in root.findall('uses-permission'):
    name = node.attrib[a + 'name']
    if name == 'com.android.vending.BILLING' or name.endswith('.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION'):
        continue
    if name.removeprefix('android.permission.') not in allowed:
        errors.append('unexpected permission ' + name)
for node in app:
    if node.get(a + 'exported') == 'true':
        name = node.get(a + 'name', '')
        if node.tag == 'activity-alias' and name.endswith(('.VaultLauncher', '.NightLauncher')):
            continue
        if node.get(a + 'permission') in {'android.permission.DUMP','android.permission.BIND_JOB_SERVICE'}:
            continue
        errors.append('review exported ' + name)
if errors:
    sys.exit('\n'.join(errors))
print('Manifest privacy checks passed.')
