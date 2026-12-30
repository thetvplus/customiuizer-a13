-- Run separately on services.jar, service-connectivity.jar and service-wifi.jar
-- from one SDK 33 build. Inspect the declared overloads and decode the guards.
SELECT d.entry_name, m.method_descriptor
FROM class_methods m JOIN dex_files d USING (file_id)
WHERE (m.class_descriptor='Lcom/android/server/wm/ActivityRecord;' AND m.method_name IN ('getTask','setState'))
   OR (m.class_descriptor='Lcom/android/server/wm/Task;' AND m.method_name='removedFromRecents')
   OR (m.class_descriptor='Lcom/android/server/VpnManagerService;' AND m.method_name='systemReady')
   OR (m.class_descriptor='Lcom/android/server/connectivity/Vpn;'
       AND m.method_name IN ('updateState','prepare','startLegacyVpn'))
   OR (m.class_descriptor='Lcom/android/server/connectivity/VpnProfileStore;' AND m.method_name IN ('get','list'))
   OR (m.class_descriptor IN ('Lcom/android/server/ConnectivityService;',
                               'Landroid/net/connectivity/com/android/server/ConnectivityService;')
       AND m.method_name IN ('callCallbackForRequest','createWithLocationInfoSanitizedIfNecessaryWhenParceled',
                             'retrieveRequiredRedactions'))
   OR (m.class_descriptor='Lcom/android/server/wifi/WifiServiceImpl;' AND m.method_name='getConnectionInfo')
ORDER BY m.method_descriptor, d.entry_name;

SELECT field_descriptor FROM class_fields
WHERE (class_descriptor='Lcom/android/server/wm/ActivityRecord;' AND field_name IN ('mState','packageName','mUserId'))
   OR (class_descriptor='Lcom/android/server/wm/ActivityRecord$State;' AND field_name='RESUMED')
   OR (class_descriptor='Lcom/android/server/wm/Task;' AND field_name IN ('mTaskId','mUserId'))
   OR (class_descriptor='Lcom/android/server/VpnManagerService;'
       AND field_name IN ('mContext','mHandler','mVpns','mLockdownEnabled','mVpnProfileStore'))
   OR (class_descriptor='Lcom/android/server/connectivity/Vpn;'
       AND field_name IN ('mConnection','mVpnRunner','mPackage','mConfig','mNetworkInfo','mAlwaysOn','mLockdown','mUserId'))
ORDER BY field_descriptor;

SELECT DISTINCT method, callee FROM method_calls
WHERE (method_class='Lcom/android/server/SystemServer;'
       AND callee='Lcom/android/server/VpnManagerService;->systemReady()V')
   OR (method_class='Lcom/android/server/wm/ActivityTaskSupervisor;' AND method_name='onRecentTaskRemoved'
       AND callee='Lcom/android/server/wm/Task;->removedFromRecents()V')
   OR (method_class='Lcom/android/server/VpnManagerService;' AND callee_class='Lcom/android/server/connectivity/Vpn;'
       AND callee_name IN ('startLegacyVpn','prepare'))
   OR (method_class IN ('Lcom/android/server/ConnectivityService;',
                        'Landroid/net/connectivity/com/android/server/ConnectivityService;')
       AND ((method_name='callCallbackForRequest' AND callee_name='createWithLocationInfoSanitizedIfNecessaryWhenParceled')
         OR (method_name='createWithLocationInfoSanitizedIfNecessaryWhenParceled'
             AND callee_name IN ('getApplicableRedactions','retrieveRequiredRedactions'))
         OR (method_name='retrieveRequiredRedactions'
             AND callee_name IN ('hasLocationPermission','hasLocalMacAddressPermission','hasSettingsPermission'))))
   OR (method_class='Lcom/android/server/wifi/WifiServiceImpl;' AND method_name='getConnectionInfo'
       AND callee_name IN ('enforceAccessPermission','enforceCanAccessScanResults','getApplicableRedactions','makeCopy'))
ORDER BY method, callee;
