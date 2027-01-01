-- SDK 33. Run separately on SystemUI, services, Wi-Fi and Bluetooth service JARs, NFC and TeleService.
-- The service request can return before the controller reaches its final state.
SELECT d.entry_name, m.method_descriptor
FROM class_methods m JOIN dex_files d USING (file_id)
WHERE (m.class_descriptor='Lcom/android/server/accessibility/AccessibilityManagerService;' AND m.method_name='<init>')
   OR (m.class_descriptor='Lcom/android/server/wifi/WifiServiceImpl;'
       AND m.method_name IN ('getWifiEnabledState','setWifiEnabled','setWifiEnabledInternal'))
   OR (m.class_descriptor='Lcom/android/server/bluetooth/BluetoothManagerService;'
       AND m.method_name IN ('getState','enable','disable','sendEnableMsg','sendDisableMsg'))
   OR (m.class_descriptor='Lcom/android/nfc/NfcService$NfcAdapterService;'
       AND m.method_name IN ('getState','enable','disable'))
   OR (m.class_descriptor='Lcom/android/systemui/statusbar/policy/LocationControllerImpl;'
       AND m.method_name IN ('isLocationEnabled','setLocationEnabled'))
   OR (m.class_descriptor='Lcom/android/systemui/statusbar/policy/HotspotControllerImpl;'
       AND m.method_name IN ('isHotspotReady','isHotspotTransient','isHotspotSupported','isHotspotEnabled',
                             'setHotspotEnabled','onStateChanged','maybeResetSoftApState'))
ORDER BY d.entry_name, m.method_descriptor;

-- Compare the API descriptors actually invoked by SystemUI with the service-side declarations above.
SELECT DISTINCT method, callee FROM method_calls
WHERE (callee_class='Landroid/net/wifi/WifiManager;' AND callee_name IN ('getWifiState','setWifiEnabled'))
   OR (callee_class='Landroid/bluetooth/BluetoothAdapter;' AND callee_name IN ('getState','enable','disable'))
   OR (callee_class='Landroid/nfc/NfcAdapter;' AND callee_name IN ('getDefaultAdapter','getAdapterState','enable','disable'))
   OR (callee_class='Landroid/telephony/TelephonyManager;' AND callee_name IN ('isDataEnabled','setDataEnabled'))
   OR (method_class='Lcom/android/settingslib/net/DataUsageController;' AND method_name='getTelephonyManager'
       AND callee_name IN ('getDefaultDataSubscriptionId','createForSubscriptionId'))
   OR (method_class='Lcom/android/systemui/qs/tiles/MiuiHotspotTile;'
       AND callee_class='Lcom/android/systemui/statusbar/policy/HotspotController;')
ORDER BY method, callee;

SELECT DISTINCT method, callee FROM method_calls
WHERE (method_class='Lcom/android/server/wifi/WifiServiceImpl;'
       AND method_name IN ('setWifiEnabled','setWifiEnabledInternal')
       AND callee_name IN ('enforceChangePermission','post','setWifiEnabledInternal','handleWifiToggled'))
   OR (method_class='Lcom/android/server/bluetooth/BluetoothManagerService;'
       AND method_name IN ('enable','disable','sendEnableMsg','sendDisableMsg')
       AND callee_name IN ('checkBluetoothPermissions','sendEnableMsg','sendDisableMsg','sendMessage'))
   OR (method_class='Lcom/android/nfc/NfcService$NfcAdapterService;' AND method_name IN ('enable','disable')
       AND callee_name IN ('enforceAdminPermissions','execute'))
   OR (method_class='Lcom/android/systemui/statusbar/policy/LocationControllerImpl;' AND method_name='setLocationEnabled'
       AND callee_name IN ('getUserId','isUserLocationRestricted','updateLocationEnabled'))
   OR (method_class='Lcom/android/systemui/statusbar/policy/HotspotControllerImpl;'
       AND method_name IN ('isHotspotSupported','setHotspotEnabled','onStateChanged')
       AND callee_name IN ('isUserAdmin','startTethering','stopTethering','maybeResetSoftApState'))
ORDER BY method, callee;

-- The ready state and a pending request are separate conditions. Decode both methods before inferring eligibility.
SELECT DISTINCT method, using_type, field FROM method_field_accesses
WHERE method_class='Lcom/android/systemui/statusbar/policy/HotspotControllerImpl;'
  AND method_name IN ('isHotspotReady','isHotspotTransient','isHotspotEnabled','setHotspotEnabled',
                      'onStateChanged','maybeResetSoftApState')
  AND field_name IN ('mHotspotState','mWaitingForTerminalState')
ORDER BY method, using_type, field;

-- The ITelephony implementation name varies across builds. Keep the user-data paths for both data stacks.
SELECT DISTINCT d.entry_name, a.method, a.callee
FROM method_calls a JOIN classes c ON c.file_id=a.file_id AND c.descriptor=a.method_class
JOIN dex_files d ON d.file_id=a.file_id
WHERE c.superclass_descriptor='Lcom/android/internal/telephony/ITelephony$Stub;'
  AND a.method_name IN ('isDataEnabledForReason','setDataEnabledForReason')
  AND a.callee_name IN ('getPhoneId','isUsingNewDataStack','isUserDataEnabled','isDataEnabledForReason',
                        'setDataEnabled','enforceCallingOrSelfPermission','enforceModifyPermission')
ORDER BY d.entry_name, a.method, a.callee;
