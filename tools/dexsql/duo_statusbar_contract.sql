-- Android 13 SystemUI. Keep declarations separate from invoke references.
SELECT file_id, source_path, entry_name FROM dex_files ORDER BY file_id;

SELECT file_id, method_descriptor FROM class_methods
WHERE (class_descriptor = 'Lcom/android/systemui/Dependency;' AND method_name = 'get')
   OR (class_descriptor = 'Lcom/android/systemui/statusbar/views/MiuiBatteryMeterView;'
       AND method_name IN ('onAttachedToWindow', 'onDetachedFromWindow', 'onDarkChanged', 'updateAll'))
   OR (class_descriptor IN ('Lcom/android/systemui/statusbar/policy/MiuiBatteryControllerImpl;',
                            'Lcom/android/systemui/statusbar/policy/BatteryControllerImpl;')
       AND method_name IN ('fireBatteryLevelChanged', 'firePowerSaveChanged'))
   OR (class_descriptor IN ('Lcom/android/systemui/statusbar/policy/MiuiWifiSignalController;',
                            'Lcom/android/systemui/statusbar/connectivity/MobileSignalController;')
       AND method_name = 'notifyListeners')
   OR (class_descriptor = 'Lcom/android/systemui/statusbar/mobile/MobileStatusTracker$MobileTelephonyCallback;'
       AND method_name = 'onActiveDataSubscriptionIdChanged')
   OR (class_descriptor = 'Lcom/android/systemui/statusbar/connectivity/CallbackHandler;'
       AND method_name IN ('setIsAirplaneMode', 'setSubs'))
   OR (class_descriptor IN ('Lcom/android/systemui/statusbar/StatusBarWifiView;',
                            'Lcom/android/systemui/statusbar/StatusBarMobileView;')
       AND method_name IN ('applyWifiState', 'applyMobileState', 'updateState', 'setVisibleState'))
   OR (class_descriptor = 'Lcom/android/systemui/statusbar/phone/MiuiPhoneStatusBarPolicy;'
       AND method_name = 'updateHeadsetPlug')
   OR (class_descriptor = 'Lcom/android/systemui/statusbar/policy/BluetoothControllerImpl;'
       AND method_name IN ('<init>', 'getDevices', 'onActiveDeviceChanged', 'onBluetoothStateChanged',
                           'updateConnected', 'onConnectionStatusFetched',
                           'updateActive', 'updateAudioProfile', 'setBluetoothBattery'))
   OR (class_descriptor = 'Lcom/android/settingslib/bluetooth/CachedBluetoothDevice;'
       AND method_name = 'isConnected')
ORDER BY method_descriptor;

-- The battery level and radio state members can belong to superclasses.
SELECT file_id, field_descriptor FROM class_fields
WHERE (class_descriptor = 'Lcom/android/systemui/statusbar/views/MiuiBatteryMeterView;'
       AND field_name = 'mBatteryPercentView')
   OR (class_descriptor IN ('Lcom/android/systemui/statusbar/policy/BatteryControllerImpl;',
                            'Lcom/android/systemui/statusbar/policy/MiuiBatteryControllerImpl;')
       AND field_name IN ('mLevel', 'mCharging', 'mPowerSave'))
   OR (class_descriptor IN ('Lcom/android/systemui/statusbar/connectivity/SignalController;',
                            'Lcom/android/systemui/statusbar/policy/MiuiWifiSignalController;',
                            'Lcom/android/systemui/statusbar/connectivity/MobileSignalController;')
       AND field_name = 'mCurrentState')
   OR (class_descriptor = 'Lcom/android/systemui/statusbar/connectivity/NetworkControllerImpl;'
       AND field_name IN ('mWifiSignalController', 'mMobileSignalControllers', 'mAirplaneMode'))
   OR (class_descriptor = 'Lcom/android/systemui/statusbar/connectivity/MobileSignalController;'
       AND field_name = 'mSubscriptionInfo')
   OR (class_descriptor = 'Lcom/android/systemui/statusbar/mobile/TelephonyIcons;'
       AND field_name = 'TELEPHONY_SIGNAL_STRENGTH')
   OR (class_descriptor = 'Lcom/android/systemui/statusbar/policy/BluetoothControllerImpl;'
       AND field_name IN ('mBluetoothBattery', 'mConnectedDevices', 'mConnectionState', 'mAudioProfileOnly',
                          'mIsActive', 'mEnabled', 'mContext', 'mLocalBluetoothManager'))
   OR (class_descriptor = 'Lcom/android/settingslib/bluetooth/CachedBluetoothDevice;' AND field_name = 'mDevice')
   OR (class_descriptor IN ('Lcom/android/systemui/statusbar/SignalIcon$State;',
                            'Lcom/android/systemui/statusbar/SignalIcon$MobileState;',
                            'Lcom/android/systemui/statusbar/policy/MiuiWifiSignalController$WifiState;')
       AND field_name IN ('level', 'connected', 'enabled', 'inetCondition'))
   OR (class_descriptor IN ('Lcom/android/systemui/statusbar/StatusBarWifiView;',
                            'Lcom/android/systemui/statusbar/StatusBarMobileView;')
       AND field_name = 'mState')
   OR (class_descriptor IN ('Lcom/android/systemui/statusbar/phone/StatusBarSignalPolicy$SignalIconState;',
                            'Lcom/android/systemui/statusbar/phone/StatusBarSignalPolicy$MobileIconState;',
                            'Lcom/android/systemui/statusbar/phone/StatusBarSignalPolicy$WifiIconState;',
                            'Lcom/android/systemui/statusbar/connectivity/IconState;')
       AND field_name = 'visible')
ORDER BY field_descriptor;

-- Capture the write sites, not the order of a vendor callback's parameters.
SELECT DISTINCT file_id, method, field FROM method_field_accesses
WHERE field_class = 'Lcom/android/systemui/statusbar/policy/BluetoothControllerImpl;'
  AND field_name IN ('mConnectionState', 'mAudioProfileOnly', 'mIsActive', 'mEnabled', 'mBluetoothBattery')
  AND using_type = 'put' AND method_name <> '<init>'
ORDER BY field, method;

SELECT DISTINCT file_id, method, callee FROM method_calls
WHERE callee IN ('Lcom/android/systemui/statusbar/policy/BluetoothControllerImpl;->updateActive()V',
                 'Lcom/android/systemui/statusbar/policy/BluetoothControllerImpl;->updateAudioProfile()V',
                 'Lcom/android/systemui/statusbar/policy/BluetoothControllerImpl;->updateConnected()V')
ORDER BY callee, method;

-- Cached devices and profile connection state are different inputs to the UI.
SELECT DISTINCT file_id, method, callee FROM method_calls
WHERE (method_class = 'Lcom/android/systemui/statusbar/policy/BluetoothControllerImpl;'
       AND method_name IN ('getDevices', 'updateConnected')
       AND callee_name IN ('getCachedDeviceManager', 'getCachedDevicesCopy', 'getDevices',
                           'isConnected', 'onConnectionStatusFetched', 'sendEmptyMessage'))
   OR (method_class = 'Lcom/android/settingslib/bluetooth/CachedBluetoothDevice;'
       AND method_name = 'isConnected' AND callee_name = 'getProfileConnectionState')
ORDER BY method, callee;

-- The cache is a copy. Bonded devices enter through the adapter, independently of profile updates.
SELECT file_id, method_descriptor FROM class_methods
WHERE (class_descriptor = 'Lcom/android/settingslib/bluetooth/CachedBluetoothDevice;'
       AND method_name IN ('getDevice', 'getAddress', 'getBondState', 'getProfileConnectionState'))
   OR (class_descriptor = 'Lcom/android/settingslib/bluetooth/CachedBluetoothDeviceManager;'
       AND method_name = 'getCachedDevicesCopy')
   OR (class_descriptor = 'Lcom/android/settingslib/bluetooth/BluetoothEventManager;'
       AND method_name = 'readPairedDevices')
   OR (class_descriptor = 'Lcom/android/systemui/statusbar/policy/BluetoothControllerImpl;'
       AND method_name = 'getConnectedDevices')
   OR (class_descriptor = 'Lcom/android/systemui/keyguard/KeyguardViewMediator;'
       AND method_name = 'setupLocked')
ORDER BY method_descriptor, file_id;

SELECT DISTINCT file_id, method, callee FROM method_calls
WHERE (method_class = 'Lcom/android/settingslib/bluetooth/BluetoothEventManager;'
       AND method_name = 'readPairedDevices' AND callee_name IN ('getBondedDevices', 'findDevice', 'addDevice'))
   OR (method_class = 'Lcom/android/settingslib/bluetooth/LocalBluetoothAdapter;'
       AND method_name = 'getBondedDevices' AND callee = 'Landroid/bluetooth/BluetoothAdapter;->getBondedDevices()Ljava/util/Set;')
   OR (method_class IN ('Lcom/android/settingslib/bluetooth/LocalBluetoothManager;',
                        'Lcom/android/settingslib/bluetooth/LocalBluetoothProfileManager;')
       AND callee = 'Lcom/android/settingslib/bluetooth/BluetoothEventManager;->readPairedDevices()Z')
   OR (method_class = 'Lcom/android/settingslib/bluetooth/CachedBluetoothDevice;'
       AND method_name IN ('getAddress', 'getBondState', 'getProfileConnectionState')
       AND callee_name IN ('getAddress', 'getBondState', 'getConnectionStatus'))
ORDER BY method, callee, file_id;
