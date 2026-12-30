-- Use the same Android 13 build for services and SystemUI. Inspect the
-- decoded guards in updateState and onMiuiAlarmChanged before changing them.
SELECT d.entry_name, m.method_descriptor FROM class_methods m JOIN dex_files d USING (file_id)
WHERE (m.class_descriptor='Lcom/android/server/alarm/AlarmManagerService;' AND m.method_name='getNextAlarmClockImpl')
   OR (m.class_descriptor='Lcom/android/systemui/statusbar/phone/PhoneStatusBarPolicy;' AND m.method_name='updateAlarm')
   OR (m.class_descriptor='Lcom/android/systemui/statusbar/phone/MiuiPhoneStatusBarPolicy;'
       AND m.method_name IN ('onMiuiAlarmChanged','updateBluetooth','updateVolumeZen'))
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
       AND method_name IN ('onMiuiAlarmChanged','updateBluetooth','updateVolumeZen') AND callee_name='setIconVisibility')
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

-- The ordinary controller is present in both families. Check which operations the
-- optional left controller actually declares before rerouting a slot.
SELECT d.entry_name, m.method_descriptor
FROM class_methods m JOIN dex_files d USING (file_id)
WHERE (m.class_descriptor IN ('Lcom/android/systemui/statusbar/phone/StatusBarIconControllerImpl;',
                              'Lcom/android/systemui/statusbar/phone/MiuiDripLeftStatusBarIconControllerImpl;')
       AND m.method_name IN ('setIcon','setIconVisibility','setSignalIcon','setMobileIcons','removeAllIconsForSlot',
                             'addIconGroup','removeIconGroup','refreshIconGroup'))
   OR m.method_descriptor IN (
       'Lcom/android/systemui/Dependency;->get(Ljava/lang/Class;)Ljava/lang/Object;',
       'Lcom/android/systemui/statusbar/phone/StatusBarIconList;-><init>([Ljava/lang/String;)V',
       'Lcom/android/systemui/statusbar/phone/StatusBarIconController$IconManager;->setBlockList(Ljava/util/List;)V',
       'Lcom/android/systemui/statusbar/views/MiuiStatusIconContainer;->setIgnoredSlots(Ljava/util/List;)V',
       'Lcom/android/systemui/statusbar/views/NetworkSpeedView;->setBlocked(Z)V',
       'Lcom/android/systemui/statusbar/phone/MiuiCollapsedStatusBarFragment;->initMiuiViewsOnViewCreated(Landroid/view/View;)V')
   OR (m.class_descriptor='Lcom/android/systemui/statusbar/phone/MiuiPhoneStatusBarView;' AND m.method_name='updateCutoutLocation')
ORDER BY d.entry_name, m.method_descriptor;

SELECT field_descriptor FROM class_fields
WHERE (class_descriptor='Lcom/android/systemui/statusbar/phone/MiuiDripLeftStatusBarIconControllerImpl;' AND field_name='mIconGroups')
   OR (class_descriptor='Lcom/android/systemui/statusbar/phone/StatusBarIconController$IconManager;'
       AND field_name IN ('mGroup','mController','mBlockList'))
   OR (class_descriptor='Lcom/android/systemui/statusbar/phone/MiuiPhoneStatusBarView;'
       AND field_name IN ('mCurrentStatusBarType','mDripNetworkSpeedView','mDripStatusBarLeftStatusIconArea'))
   OR (class_descriptor LIKE '%/CollapsedStatusBarFragment;' AND field_name='mStatusBar')
ORDER BY field_descriptor;

-- zeus uses Collections.EMPTY_LIST instead of SIMPLIFY_BLOCK_LIST in the non-drip layout.
SELECT DISTINCT method, field FROM method_field_accesses
WHERE (method_class='Lcom/android/systemui/statusbar/phone/MiuiEndIconManager;'
       AND method_name IN ('<init>','setDripEnd') AND field_name IN ('RIGHT_BLOCK_LIST','SIMPLIFY_BLOCK_LIST','EMPTY_LIST'))
   OR (field_name='RIGHT_BLOCK_LIST' AND field LIKE 'Lcom/android/systemui/statusbar/phone/MiuiIconManagerUtils;%')
   OR (method_class IN ('Lcom/android/systemui/statusbar/phone/StatusBarIconControllerImpl;',
                         'Lcom/android/systemui/statusbar/phone/MiuiDripLeftStatusBarIconControllerImpl;')
       AND method_name='<init>' AND field_name IN ('config_statusBarIcons','config_drip_left_statusBarIcons'))
ORDER BY method, field;

SELECT DISTINCT method, callee FROM method_calls
WHERE (method_class IN ('Lcom/android/systemui/statusbar/phone/StatusBarSignalPolicy;',
                         'Lcom/android/systemui/statusbar/phone/MiuiStatusBarSignalPolicy;')
       AND callee_class='Lcom/android/systemui/statusbar/phone/StatusBarIconController;'
       AND callee_name IN ('setIcon','setIconVisibility','setSignalIcon','setMobileIcons','removeAllIconsForSlot'))
   OR (method_class IN ('Lcom/android/systemui/statusbar/phone/StatusBarIconControllerImpl;',
                         'Lcom/android/systemui/statusbar/phone/MiuiDripLeftStatusBarIconControllerImpl;')
       AND method_name='setMobileIcons' AND callee_name='reverse')
   OR (method_class='Lcom/android/systemui/statusbar/phone/MiuiCollapsedStatusBarFragment;'
       AND callee_class='Lcom/android/systemui/statusbar/phone/MiuiDripLeftStatusBarIconControllerImpl;'
       AND callee_name IN ('addIconGroup','removeIconGroup'))
   OR (method_class='Lcom/android/systemui/statusbar/phone/StatusBarIconController$IconManager;'
       AND method_name='setBlockList' AND callee_name IN ('refreshIconGroup','setBlocked'))
   OR (method_class='Lcom/android/systemui/statusbar/phone/MiuiPhoneStatusBarView;'
       AND method_name='updateCutoutLocation' AND callee_name IN ('setIgnoredSlots','setBlocked','setDripEnd'))
ORDER BY method, callee;

-- The superclass binds clock and cutout on both layouts. Check the tree in
-- res/layout/status_bar.xml and system_icons.xml from the same APK as well.
SELECT field_descriptor FROM class_fields
WHERE (class_descriptor='Lcom/android/systemui/statusbar/phone/PhoneStatusBarView;'
       AND field_name IN ('mClock','mBattery','mCutoutSpace'))
   OR (class_descriptor='Lcom/android/systemui/statusbar/phone/MiuiPhoneStatusBarView;'
       AND field_name IN ('mStatusBarLeftContainer','mSystemIconArea','mMiuiClock','mStatusBarStatusIcons',
                          'mFullscreenStatusBarNotificationIconArea','mDripStatusBarNotificationIconArea','mStatusBatteryContainer'))
   OR (class_descriptor='Lcom/android/systemui/statusbar/views/MiuiStatusBatteryContainer;'
       AND field_name IN ('mStatusIcon','mBattery'))
   OR (class_descriptor IN ('Lcom/android/systemui/statusbar/phone/fragment/CollapsedStatusBarFragment;',
                            'Lcom/android/systemui/statusbar/phone/MiuiCollapsedStatusBarFragment;')
       AND field_name IN ('mClockView','mDripNetworkSpeedSplitter','mSystemIconArea'))
ORDER BY field_descriptor;

SELECT d.entry_name, m.method_descriptor FROM class_methods m JOIN dex_files d USING (file_id)
WHERE (m.class_descriptor IN ('Lcom/android/systemui/statusbar/phone/PhoneStatusBarView;',
                              'Lcom/android/systemui/statusbar/phone/MiuiPhoneStatusBarView;')
       AND m.method_name IN ('onFinishInflate','onAttachedToWindow','updateNotificationIconAreaInnnerParent'))
   OR (m.class_descriptor='Lcom/android/systemui/statusbar/phone/MiuiCollapsedStatusBarFragment;'
       AND m.method_name IN ('showSystemIconArea','hideSystemIconArea'))
   OR (m.class_descriptor='Lcom/android/systemui/statusbar/policy/FakeStatusBarViewControllerImpl;'
       AND m.method_name IN ('setStatusBarStatusIcons','adjustRealStatusIcons','setRealStatusIcons','updateFakeStatusIconsSize'))
   OR (m.class_descriptor='Lcom/android/systemui/statusbar/views/NetworkSpeedView;'
       AND m.method_name IN ('getSlot','setVisibilityByController','setNetworkSpeed'))
   OR (m.class_descriptor='Lcom/android/systemui/plugins/DarkIconDispatcher;'
       AND m.method_name IN ('addDarkReceiver','removeDarkReceiver'))
ORDER BY d.entry_name, m.method_descriptor;

SELECT DISTINCT method, field FROM method_field_accesses
WHERE (method_class IN ('Lcom/android/systemui/statusbar/phone/PhoneStatusBarView;',
                         'Lcom/android/systemui/statusbar/phone/MiuiPhoneStatusBarView;')
       AND method_name IN ('onFinishInflate','updateCutoutLocation','onAttachedToWindow','updateNotificationIconAreaInnnerParent')
       AND field_name IN ('mClock','mStatusBarLeftContainer','mSystemIconArea','mStatusBatteryContainer',
                          'clock','system_icons','system_icon_area','drip_notification_icon_area','fullscreen_notification_icon_area'))
   OR (method_class='Lcom/android/systemui/statusbar/phone/fragment/CollapsedStatusBarFragment;'
       AND method_name='onViewCreated' AND field_name IN ('system_icons','drip_left_statusIcons'))
   OR (method_class='Lcom/android/systemui/statusbar/views/MiuiStatusBatteryContainer;'
       AND method_name IN ('onMeasure','onLayout') AND field_name IN ('mStatusIcon','mBattery'))
ORDER BY method, field;

SELECT DISTINCT method, callee FROM method_calls
WHERE (method_class='Lcom/android/systemui/statusbar/phone/MiuiPhoneStatusBarView;'
       AND method_name='onAttachedToWindow' AND callee_name='setStatusBarStatusIcons')
   OR (method_class='Lcom/android/systemui/statusbar/policy/FakeStatusBarViewControllerImpl;'
       AND callee_name IN ('setRealStatusIcons','adjustRealStatusIcons','addOnLayoutChangeListener',
                           'removeOnLayoutChangeListener','getWidth','getHeight'))
   OR (method_class='Lcom/android/systemui/statusbar/phone/MiuiCollapsedStatusBarFragment;'
       AND method_name IN ('showSystemIconArea','hideSystemIconArea') AND callee_name IN ('animateShow','animateHide'))
   OR (method_class='Lcom/android/systemui/statusbar/phone/StatusBarIconController$DarkIconManager;'
       AND method_name IN ('onIconAdded','onRemoveIcon','destroy') AND callee_name IN ('addDarkReceiver','removeDarkReceiver'))
ORDER BY method, callee;
