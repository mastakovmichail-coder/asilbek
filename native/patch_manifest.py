import re

P = 'android/app/src/main/AndroidManifest.xml'
s = open(P, encoding='utf-8').read()

perms = ['CALL_PHONE', 'READ_CONTACTS', 'WRITE_CONTACTS', 'READ_CALL_LOG', 'READ_PHONE_STATE',
         'ANSWER_PHONE_CALLS', 'POST_NOTIFICATIONS', 'USE_FULL_SCREEN_INTENT', 'WAKE_LOCK', 'REQUEST_INSTALL_PACKAGES', 'REQUEST_IGNORE_BATTERY_OPTIMIZATIONS']
ins = ''.join('    <uses-permission android:name="android.permission.%s" />\n' % p for p in perms)
s, n = re.subn(r'(<manifest[^>]*>\s*)', lambda m: m.group(1) + ins, s, count=1)
assert n, 'manifest tag not found'

old = 'android:launchMode="singleTask"'
assert old in s, 'launchMode not found'
s = s.replace(old, old + ' android:showWhenLocked="true" android:turnScreenOn="true"', 1)

filters = '''
            <intent-filter>
                <action android:name="android.intent.action.DIAL" />
                <category android:name="android.intent.category.DEFAULT" />
            </intent-filter>
            <intent-filter>
                <action android:name="android.intent.action.DIAL" />
                <category android:name="android.intent.category.DEFAULT" />
                <data android:scheme="tel" />
            </intent-filter>
            <intent-filter>
                <action android:name="android.intent.action.VIEW" />
                <category android:name="android.intent.category.DEFAULT" />
                <category android:name="android.intent.category.BROWSABLE" />
                <data android:scheme="tel" />
            </intent-filter>
        '''
assert '</activity>' in s, 'activity end not found'
s = s.replace('</activity>', filters + '</activity>', 1)

extra = '''
        <service
            android:name=".PhoneInCallService"
            android:exported="true"
            android:permission="android.permission.BIND_INCALL_SERVICE">
            <meta-data android:name="android.telecom.IN_CALL_SERVICE_UI" android:value="true" />
            <intent-filter>
                <action android:name="android.telecom.InCallService" />
            </intent-filter>
        </service>
        <receiver android:name=".CallActionReceiver" android:exported="false" />
    '''
assert '</application>' in s, 'application end not found'
s = s.replace('</application>', extra + '</application>', 1)

open(P, 'w', encoding='utf-8').write(s)
print('manifest patched')
