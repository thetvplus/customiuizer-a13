-- MIUI 14 SystemUI. Keep declarations separate from invoke references.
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
       AND method_name IN ('onActiveDeviceChanged', 'onBluetoothStateChanged', 'updateConnected',
                           'updateActive', 'updateAudioProfile', 'setBluetoothBattery'))
ORDER BY method_descriptor;

-- The battery level and radio state members can belong to superclasses.
SELECT file_id, field_descriptor FROM class_fields
WHERE class_descriptor GLOB 'Lcom/android/systemui/statusbar/*'
  AND field_name IN ('mBatteryPercentView', 'mLevel', 'mCharging', 'mPowerSave', 'mCurrentState',
                     'mWifiSignalController', 'mMobileSignalControllers', 'mAirplaneMode',
                     'mSubscriptionInfo', 'TELEPHONY_SIGNAL_STRENGTH', 'mBluetoothBattery',
                     'mConnectedDevices', 'mConnectionState', 'mAudioProfileOnly', 'mIsActive')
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
