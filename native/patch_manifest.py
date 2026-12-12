P = 'android/app/src/main/AndroidManifest.xml'
s = open(P, encoding='utf-8').read()
extra = '''
        <activity
            android:name=".SchoolActivity"
            android:exported="false"
            android:configChanges="orientation|screenSize|keyboardHidden|smallestScreenSize|screenLayout"
            android:theme="@android:style/Theme.DeviceDefault.NoActionBar" />
    '''
assert '</application>' in s, 'application end not found'
s = s.replace('</application>', extra + '</application>', 1)
if 'android.permission.INTERNET' not in s:
    s = s.replace('</manifest>', '    <uses-permission android:name="android.permission.INTERNET" />\n</manifest>', 1)
s = s.replace('<application', '<application android:usesCleartextTraffic="true"', 1) if 'usesCleartextTraffic' not in s else s
open(P, 'w', encoding='utf-8').write(s)
print('manifest patched')
