-- Use the same Android 13 build for services and SystemUI. Inspect the
-- decoded guards in updateState and onMiuiAlarmChanged before changing them.
SELECT d.entry_name, m.method_descriptor FROM class_methods m JOIN dex_files d USING (file_id)
WHERE (m.class_descriptor='Lcom/android/server/alarm/AlarmManagerService;' AND m.method_name='getNextAlarmClockImpl')
   OR (m.class_descriptor='Lcom/android/systemui/statusbar/phone/PhoneStatusBarPolicy;' AND m.method_name='updateAlarm')
   OR (m.class_descriptor='Lcom/android/systemui/statusbar/phone/MiuiPhoneStatusBarPolicy;'
       AND m.method_name IN ('onMiuiAlarmChanged','updateBluetooth'))
   OR (m.class_descriptor IN ('Lcom/android/keyguard/clock/MiuiKeyguardSingleClock;',
                               'Lcom/android/keyguard/clock/MiuiKeyguardCenterVerticalClock;',
                               'Lcom/android/keyguard/clock/MiuiKeyguardLeftTopLargeClock;',
                               'Lcom/android/keyguard/clock/MiuiKeyguardDualClock;',
                               'Lcom/miui/clock/MiuiBaseClock;', 'Lcom/miui/clock/MiuiCenterHorizontalClock;',
                               'Lcom/miui/clock/MiuiLeftTopClock;', 'Lcom/miui/clock/MiuiLeftTopLargeClock;',
                               'Lcom/miui/clock/MiuiVerticalClock;', 'Lcom/miui/clock/MiuiDualClock;')
       AND m.method_descriptor LIKE '%->updateTime()V')
   OR (m.class_descriptor IN ('Lcom/android/keyguard/clock/KeyguardClockContainer;',
                               'Lcom/miui/clock/MiuiClockController;') AND m.method_name='addClockView')
   OR (m.class_descriptor='Lcom/android/systemui/statusbar/views/MiuiBatteryMeterView;'
       AND m.method_name IN ('initMiuiView','updateChargeAndText'))
   OR (m.class_descriptor='Lcom/android/systemui/statusbar/connectivity/MobileSignalController;' AND m.method_name='getMobileTypeName')
   OR (m.class_descriptor='Lcom/android/systemui/statusbar/StatusBarWifiView;'
       AND m.method_name IN ('applyWifiState','initViewState','updateState'))
   OR (m.class_descriptor='Lcom/android/systemui/statusbar/phone/StatusBarSignalPolicy$WifiIconState;'
       AND m.method_name IN ('copy','copyTo','equals'))
ORDER BY m.method_descriptor;

SELECT field_descriptor FROM class_fields
WHERE (class_descriptor='Lcom/android/systemui/statusbar/phone/PhoneStatusBarPolicy;'
       AND field_name IN ('mHasAlarm','mNextAlarm','mNextAlarmController','mSlotAlarmClock','mSlotBluetooth','mBluetooth','mIconController'))
   OR (class_descriptor='Lcom/android/systemui/statusbar/phone/MiuiPhoneStatusBarPolicy;'
       AND field_name='miuiDripLeftStatusBarIconController')
   OR (class_descriptor='Lcom/android/systemui/statusbar/policy/MiuiNextAlarmControllerImpl;' AND field_name='mCurrentUserId')
   OR (class_descriptor='Lcom/android/systemui/statusbar/StatusBarWifiView;'
       AND field_name IN ('mState','mWifiStandardView','mWifiActivityView'))
   OR (class_descriptor='Lcom/android/systemui/statusbar/phone/StatusBarSignalPolicy$WifiIconState;'
       AND field_name IN ('wifiStandard','showWifiStandard'))
   OR (class_descriptor='Lcom/android/systemui/statusbar/views/MiuiBatteryMeterView;'
       AND field_name IN ('mBatteryPercentMarkView','mBatteryPercentView','mBatteryChargingView','mBatteryChargingInView'))
   OR (class_descriptor LIKE 'Lcom/android/keyguard/clock/MiuiKeyguard%Clock;'
       AND field_name IN ('mMiuiBaseClock','mMiuiDualClock','mMiuiCenterHorizontalClock','mMiuiNoticationStateClock'))
   OR (class_descriptor LIKE 'Lcom/miui/clock/Miui%Clock;'
       AND field_name IN ('mCurrentDate','mCurrentDateLarge','mLocalDate','mResidentDate'))
   OR (class_descriptor='Lcom/miui/clock/MiuiClockController;' AND field_name='mContainer')
ORDER BY field_descriptor;

SELECT DISTINCT method, callee FROM method_calls
WHERE (method_class LIKE 'Lcom/android/server/alarm/AlarmManagerService$%;'
       AND method_name='getNextAlarmClock' AND callee_name IN ('handleIncomingUser','getNextAlarmClockImpl'))
   OR (method_class LIKE 'Lcom/android/systemui/statusbar/phone/PhoneStatusBarPolicy$%;'
       AND method_name IN ('onAlarmChanged','onNextAlarmChanged'))
   OR (method_class='Lcom/android/systemui/statusbar/phone/MiuiPhoneStatusBarPolicy;'
       AND method_name IN ('onMiuiAlarmChanged','updateBluetooth') AND callee_name='setIconVisibility')
   OR (method_class='Lcom/android/systemui/statusbar/StatusBarWifiView;'
       AND method_name='applyWifiState' AND callee_name IN ('copy','equals','initViewState','updateState'))
   OR (method_class LIKE 'Lcom/android/keyguard/clock/MiuiKeyguard%Clock;'
       AND method_name='updateTime' AND callee_name='updateTime')
   OR (method_class IN ('Lcom/android/keyguard/clock/KeyguardClockContainer;', 'Lcom/miui/clock/MiuiClockController;')
       AND method_name='addClockView' AND callee_name IN ('<init>','addView','inflate'))
ORDER BY method, callee;

SELECT DISTINCT method, value FROM method_strings
WHERE method_class='Lcom/android/systemui/statusbar/policy/MiuiNextAlarmControllerImpl;'
  AND value='next_alarm_clock_formatted'
ORDER BY method;
