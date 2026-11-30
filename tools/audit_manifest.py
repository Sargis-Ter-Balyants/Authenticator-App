"""Validate the AGP merged manifest before packaging AuthVault."""
import sys
import xml.etree.ElementTree as ET
from pathlib import Path

root = ET.parse(sys.argv[1]).getroot()
a = '{http://schemas.android.com/apk/res/android}'
app = root.find('application')
errors = []
for attribute, expected in [('allowBackup', 'false'), ('usesCleartextTraffic', 'false')]:
    if app.get(a + attribute) != expected:
        errors.append(attribute)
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
