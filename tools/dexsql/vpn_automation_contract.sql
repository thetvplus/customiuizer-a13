-- Run on services.jar, miui-services.jar, Settings, the launcher and the networking
-- APEX JARs from one SDK 33 build. Decode the guards before inferring behavior.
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
   OR (m.class_descriptor='Lcom/android/server/wifi/WifiServiceImpl;'
       AND m.method_name IN ('getWifiEnabledState','getConnectionInfo','getScanResults','startScan'))
   OR (m.class_descriptor='Lcom/android/server/wifi/ActiveModeWarden;' AND m.method_name='getWifiState')
   OR (m.class_descriptor='Lcom/android/server/wifi/WifiThreadRunner;'
       AND m.method_name IN ('call','runWithScissors'))
   OR (m.class_descriptor='Lcom/android/server/wifi/WifiThreadRunner$BlockingRunnable;'
       AND m.method_name='postAndWait')
   OR (m.class_descriptor='Lcom/android/server/wifi/util/WifiPermissionsUtil;'
       AND m.method_name IN ('enforceCanAccessScanResults','isLocationModeEnabled','checkCallersLocationPermission'))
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
   OR (method_class='Lcom/android/systemui/shared/recents/system/ProcessManagerWrapper;'
       AND ((method_name='doSwapUPClean' AND callee_name='killTaskByTaskKey')
         OR (method_name='killTaskByTaskKey' AND callee_name IN ('setRemoveTaskNeeded','kill'))))
   OR (method_class='Lcom/android/server/wm/WindowProcessUtils;'
       AND ((method_name IN ('removeTask','removeAllTasks','removeTasks','removeTasksInPackages')
             AND callee_name='removeTaskLocked')
         OR (method_name='removeTaskLocked' AND callee_class='Lcom/android/server/wm/ActivityTaskSupervisor;'
             AND callee_name='removeTask')))
   OR (method_class='Lcom/android/server/wm/ActivityTaskSupervisor;'
       AND ((method_name='removeTask' AND callee_name='cleanUpRemovedTaskLocked')
         OR (method_name='cleanUpRemovedTaskLocked' AND callee='Lcom/android/server/wm/RecentTasks;->remove(Lcom/android/server/wm/Task;)V')))
   OR (method_class='Lcom/android/server/wm/RecentTasks;'
       AND ((method_name IN ('remove','removeAllVisibleTasks') AND callee_name='notifyTaskRemoved')
         OR (method_name='notifyTaskRemoved' AND callee_name='onRecentTaskRemoved')))
   OR (method_class='Lcom/android/server/wm/ActivityTaskSupervisor;' AND method_name='onRecentTaskRemoved'
       AND callee='Lcom/android/server/wm/Task;->removedFromRecents()V')
   OR (method_class='Lcom/android/server/VpnManagerService;' AND callee_class='Lcom/android/server/connectivity/Vpn;'
       AND callee_name IN ('startLegacyVpn','prepare'))
   OR (method_class='Lcom/android/server/connectivity/Vpn;'
       AND ((method_name='startLegacyVpn' AND callee_name='startLegacyVpnPrivileged')
         OR (method_name='startLegacyVpnPrivileged' AND callee_name='startVpnProfilePrivileged')
         OR (method_name='startVpnProfilePrivileged' AND callee IN (
              'Landroid/net/Ikev2VpnProfile;->fromVpnProfile(Lcom/android/internal/net/VpnProfile;)Landroid/net/Ikev2VpnProfile;',
              'Lcom/android/server/connectivity/Vpn$VpnRunner;->start()V'))))
   OR (method_class='Lcom/android/settings/vpn2/MiuiVpnSettings;'
       AND ((method_name IN ('onResume','onFragmentResult') AND callee_name='initVpnPreferenceList')
         OR (method_name='onFragmentResult' AND callee_class='Landroid/security/LegacyVpnProfileStore;'
             AND callee_name IN ('put','remove'))
         OR (method_name='initVpnPreferenceList' AND callee_name='loadVpnProfiles')))
   OR (method_class='Lcom/android/settings/vpn2/VpnSettings;' AND method_name='loadVpnProfiles'
       AND ((callee_class='Landroid/security/LegacyVpnProfileStore;' AND callee_name IN ('list','get'))
         OR (callee_class='Lcom/android/internal/net/VpnProfile;' AND callee_name='decode')))
   OR (method_class='Lcom/android/server/connectivity/VpnProfileStore;'
       AND method_name IN ('list','get') AND callee_class='Landroid/security/LegacyVpnProfileStore;'
       AND callee_name=method_name)
   OR (method_class IN ('Lcom/android/server/ConnectivityService;',
                        'Landroid/net/connectivity/com/android/server/ConnectivityService;')
       AND ((method_name='callCallbackForRequest' AND callee_name='createWithLocationInfoSanitizedIfNecessaryWhenParceled')
         OR (method_name='createWithLocationInfoSanitizedIfNecessaryWhenParceled'
             AND callee_name IN ('getApplicableRedactions','retrieveRequiredRedactions'))
         OR (method_name='retrieveRequiredRedactions'
             AND callee_name IN ('hasLocationPermission','hasLocalMacAddressPermission','hasSettingsPermission'))))
   OR (method_class='Lcom/android/server/wifi/WifiServiceImpl;'
       AND method_name IN ('getConnectionInfo','getScanResults','startScan')
       AND callee_name IN ('enforceAccessPermission','enforceChangePermission','enforceCanAccessScanResults',
                           'getApplicableRedactions','makeCopy'))
   OR (method_class='Lcom/android/server/wifi/WifiServiceImpl;' AND method_name='getWifiEnabledState'
       AND callee='Lcom/android/server/wifi/ActiveModeWarden;->getWifiState()I')
   OR (method_class='Lcom/android/server/wifi/ActiveModeWarden;' AND method_name='getWifiState'
       AND callee='Ljava/util/concurrent/atomic/AtomicInteger;->get()I')
   OR (method_class='Lcom/android/server/wifi/WifiServiceImpl;'
       AND method_name IN ('getConnectionInfo','getScanResults','startScan')
       AND callee_class='Lcom/android/server/wifi/WifiThreadRunner;' AND callee_name='call')
   OR (method_class='Lcom/android/server/wifi/WifiThreadRunner;'
       AND ((method_name='call' AND callee_name='runWithScissors')
         OR (method_name='runWithScissors' AND callee_name IN ('myLooper','getLooper','currentThread','postAndWait'))))
   OR (method_class='Lcom/android/server/wifi/WifiThreadRunner$BlockingRunnable;' AND method_name='postAndWait'
       AND callee_name IN ('post','uptimeMillis','wait'))
   OR (method_class='Lcom/android/server/wifi/util/WifiPermissionsUtil;' AND method_name='enforceCanAccessScanResults'
       AND callee_name IN ('isLocationModeEnabled','checkCallersLocationPermission'))
ORDER BY method, callee;
