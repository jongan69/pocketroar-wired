"""Synthetic exact manifest shared by package and mocked Play adapter tests."""
XML="""<manifest xmlns:android="http://schemas.android.com/apk/res/android" package="com.pocketroar.wired" android:versionCode="2" android:versionName="1.0.0">
<uses-sdk android:minSdkVersion="26" android:targetSdkVersion="36"/>
<uses-permission android:name="android.permission.INTERNET"/><uses-permission android:name="android.permission.CAMERA"/><uses-permission android:name="android.permission.RECORD_AUDIO"/>
<uses-permission android:name="android.permission.ACCESS_NETWORK_STATE"/><uses-permission android:name="android.permission.WAKE_LOCK"/>
<uses-permission android:name="android.permission.FOREGROUND_SERVICE"/><uses-permission android:name="android.permission.FOREGROUND_SERVICE_CONNECTED_DEVICE"/>
<uses-permission android:name="android.permission.FOREGROUND_SERVICE_CAMERA"/><uses-permission android:name="android.permission.FOREGROUND_SERVICE_MICROPHONE"/>
<uses-permission android:name="android.permission.POST_NOTIFICATIONS"/>
<permission android:name="com.pocketroar.wired.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION" android:protectionLevel="signature"/>
<uses-permission android:name="com.pocketroar.wired.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION"/>
<uses-feature android:name="android.hardware.usb.host" android:required="false"/>
<uses-feature android:name="android.hardware.camera.any" android:required="false"/>
<uses-feature android:name="android.hardware.camera" android:required="false"/>
<uses-feature android:name="android.hardware.camera.autofocus" android:required="false"/>
<uses-feature android:glEsVersion="0x00020000" android:required="true"/>
<application android:label="PocketRoar Wired" android:allowBackup="false" android:usesCleartextTraffic="false" android:fullBackupContent="@xml/no_backup_legacy" android:dataExtractionRules="@xml/no_backup_rules">
<service android:name=".StreamForegroundService" android:exported="false" android:stopWithTask="true" android:foregroundServiceType="connectedDevice|camera|microphone"/>
</application>
</manifest>"""
