-- SystemUI: A13 native tile creation includes initialization and stale scheduling.
SELECT d.entry_name, m.method_descriptor, m.access_flags
FROM class_methods m JOIN dex_files d USING (file_id)
WHERE (m.class_descriptor='Lcom/android/systemui/qs/tileimpl/MiuiQSFactory;'
       AND m.method_name IN ('createTile','createTileInternal'))
   OR (m.class_descriptor='Lcom/android/systemui/qs/tileimpl/QSTileImpl;'
       AND m.method_name IN ('click','refreshState','handleDestroy','handleLongClick'))
   OR (m.class_descriptor='Lcom/android/systemui/qs/tiles/MiuiNfcTile;'
       AND m.method_name IN ('isAvailable','getTileLabel','handleSetListening','handleShowStateMessage',
                             'getLongClickIntent','handleClick','handleSecondaryClick','handleUpdateState'))
   OR m.method_descriptor='Lcom/android/systemui/qs/tileimpl/QSTileImpl$ResourceIcon;->get(I)Lcom/android/systemui/plugins/qs/QSTile$Icon;'
ORDER BY m.method_descriptor;

SELECT field_descriptor FROM class_fields
WHERE (class_descriptor='Lcom/android/systemui/qs/tileimpl/MiuiQSFactory;' AND field_name='nfcTileProvider')
   OR (class_descriptor='Lcom/android/systemui/qs/tileimpl/QSTileImpl;' AND field_name IN ('mContext','mState'))
   OR (class_descriptor='Lcom/android/systemui/plugins/qs/QSTile$State;'
       AND field_name IN ('state','label','contentDescription','expandedAccessibilityClassName','icon'))
   OR (class_descriptor='Lcom/android/systemui/plugins/qs/QSTile$BooleanState;' AND field_name='value')
ORDER BY field_descriptor;

SELECT DISTINCT method, callee FROM method_calls
WHERE (method_class='Lcom/android/systemui/qs/tileimpl/MiuiQSFactory;' AND method_name='createTile')
   OR (method_class='Lcom/android/systemui/qs/tiles/MiuiNfcTile_Factory;' AND callee_name='newInstance')
   OR (method_class='Lcom/android/systemui/qs/tiles/MiuiNfcTile;'
       AND method_name IN ('handleSecondaryClick','handleUpdateState','handleClick','handleShowStateMessage')
       AND callee_name IN ('handleClick','handleUpdateState','disable','enable','showStateMessage'))
   OR (method_class='Lcom/android/systemui/qs/tileimpl/QSTileImpl;' AND method_name='handleLongClick'
       AND callee_name IN ('getLongClickIntent','postStartActivityDismissingKeyguard'))
   OR (method_class='Lcom/android/systemui/qs/tileimpl/QSTileImpl;' AND method_name='handleDestroy'
       AND callee_name='handleSetListening')
ORDER BY method, callee;

-- Location can be referenced from the first DEX even when policy classes live in another.
SELECT method_descriptor FROM class_methods
WHERE method_descriptor IN (
    'Lcom/android/systemui/Dependency;->get(Ljava/lang/Class;)Ljava/lang/Object;',
    'Lcom/android/systemui/statusbar/phone/CentralSurfacesImpl;->start()V',
    'Lcom/android/systemui/statusbar/policy/LocationController;->isLocationEnabled()Z',
    'Lcom/android/systemui/statusbar/policy/LocationController;->setLocationEnabled(Z)Z')
ORDER BY method_descriptor;

SELECT DISTINCT method, callee FROM method_calls
WHERE method_class IN ('Lcom/android/systemui/qs/tiles/LocationTile;', 'Lcom/android/systemui/qs/tiles/MiuiLocationTile;')
  AND callee IN ('Lcom/android/systemui/statusbar/policy/LocationController;->isLocationEnabled()Z',
                 'Lcom/android/systemui/statusbar/policy/LocationController;->setLocationEnabled(Z)Z')
ORDER BY method, callee;

-- Check each owner separately. A single DEX need not include the entire view chain.
SELECT d.entry_name, m.method_descriptor
FROM class_methods m JOIN dex_files d USING (file_id)
WHERE (m.class_descriptor='Lcom/android/keyguard/injector/KeyguardPanelViewInjector;'
       AND m.method_name IN ('onInterceptTouchEvent','onTouchEvent'))
   OR m.method_descriptor='Lcom/android/systemui/statusbar/phone/StatusBarKeyguardViewManager;->showGenericBouncer(Z)V'
ORDER BY m.method_descriptor;

SELECT d.entry_name, f.field_descriptor
FROM class_fields f JOIN dex_files d USING (file_id)
WHERE (f.class_descriptor='Lcom/android/keyguard/injector/KeyguardPanelViewInjector;'
       AND f.field_name IN ('mBottomAreaView','mPanelViewController'))
   OR (f.class_descriptor='Lcom/android/systemui/statusbar/phone/KeyguardBottomAreaView;'
       AND f.field_name='mIndicationArea')
   OR (f.class_descriptor='Lcom/android/systemui/statusbar/phone/MiuiNotificationPanelViewController;'
       AND f.field_name='statusBarKeyguardViewManager')
ORDER BY f.field_descriptor;

-- Decode setImeWindowStatus to inspect the domestic gesture and display guards.
SELECT method_descriptor FROM class_methods
WHERE (class_descriptor='Lcom/android/systemui/navigationbar/NavigationBar;'
       AND method_name IN ('setImeWindowStatus','setNavigationIconHints','checkBarModes','updateSystemUiStateFlags'))
   OR (class_descriptor='Lcom/android/systemui/navigationbar/NavigationBarView;'
       AND method_name IN ('setNavigationIconHints','orientBackButton','updateNavButtonIcons'))
   OR method_descriptor IN (
      'Lcom/android/systemui/navigationbar/NavBarHelper;->isImeShown(I)Z',
      'Lcom/android/systemui/navigationbar/gestural/EdgeBackGestureHandler;->miuiEnableGesture()Z',
      'Lcom/android/systemui/shared/recents/utilities/Utilities;->calculateBackDispositionHints(IIZZ)I')
ORDER BY method_descriptor;

SELECT field_descriptor FROM class_fields
WHERE class_descriptor='Lcom/android/systemui/navigationbar/NavigationBar;'
  AND field_name IN ('mDisplayId','mNavigationIconHints','mEdgeBackGestureHandler','mNavBarHelper')
ORDER BY field_descriptor;

SELECT DISTINCT method, callee FROM method_calls
WHERE (method_class='Lcom/android/systemui/navigationbar/NavigationBar;'
       AND method_name IN ('setImeWindowStatus','setNavigationIconHints'))
   OR (method_class='Lcom/android/systemui/navigationbar/NavigationBarView;'
       AND callee_name IN ('updateNavButtonIcons','orientBackButton'))
ORDER BY method, callee;

-- Notification colors: retain native summary and tint reset paths on row reuse.
SELECT method_descriptor FROM class_methods
WHERE (class_descriptor='Lcom/android/systemui/statusbar/notification/row/NotificationContentInflaterInjector;'
       AND method_name IN ('handle3thThemeColor','createMiuiRemoteViews','createMiuiContentView','createMiuiExpandedView','createMiuiPublicView'))
   OR (class_descriptor='Lcom/android/systemui/statusbar/notification/row/ExpandableNotificationRow;'
       AND method_name IN ('onNotificationUpdated','updateNotificationColor'))
   OR (class_descriptor='Lcom/miui/systemui/graphics/AppIconsManager;' AND method_name='getAppIconBitmap')
   OR (class_descriptor='Lcom/android/systemui/monet/ColorScheme;' AND method_name IN ('<init>','getAccent1'))
   OR (class_descriptor='Lcom/android/systemui/statusbar/notification/row/wrapper/NotificationViewWrapper;'
       AND method_name='wrap')
   OR method_descriptor IN (
      'Lcom/android/systemui/statusbar/notification/row/HybridGroupManager;->bindFromNotificationWithStyle(Lcom/android/systemui/statusbar/notification/row/HybridNotificationView;Landroid/view/View;Landroid/service/notification/StatusBarNotification;ILandroid/view/ViewGroup;)Lcom/android/systemui/statusbar/notification/row/HybridNotificationView;',
      'Lcom/android/systemui/statusbar/notification/row/wrapper/NotificationViewWrapper;->getCustomBackgroundColor()I')
ORDER BY method_descriptor;

SELECT field_descriptor FROM class_fields
WHERE (class_descriptor='Lcom/android/systemui/monet/ColorScheme;' AND field_name IN ('neutral1','neutral2'))
   OR (class_descriptor='Lcom/android/systemui/monet/Style;' AND field_name='CONTENT')
   OR (class_descriptor='Lcom/android/systemui/statusbar/notification/row/ExpandableNotificationRow;'
       AND field_name IN ('mEntry','mNotificationColor'))
   OR field_descriptor='Lcom/android/systemui/statusbar/notification/row/ActivatableNotificationView;->mCurrentBackgroundTint:I'
ORDER BY field_descriptor;

-- Decode the caller for the order of the host and app Contexts on each build.
SELECT DISTINCT method, callee FROM method_calls
WHERE (method LIKE 'Lcom/android/systemui/statusbar/notification/row/NotificationContentInflaterInjector;->createMiuiRemoteViews(%'
       AND callee_name IN ('createMiuiContentView','createMiuiExpandedView','createMiuiPublicView'))
   OR (method LIKE 'Lcom/android/systemui/statusbar/notification/row/NotificationContentInflaterInjector;->build%'
       AND callee LIKE 'Lcom/android/systemui/statusbar/notification/row/NotificationContentInflaterInjector$BuilderRemoteViews;-><init>(%')
   OR (method='Lcom/miui/systemui/graphics/AppIconsManager;->getAppIconBitmap(Ljava/lang/String;)Landroid/graphics/Bitmap;'
       AND callee_name IN ('myUserId','getAppIconBitmap'))
   OR (method='Lcom/android/systemui/statusbar/notification/row/ActivatableNotificationView;->setBackgroundTintColor(I)V'
       AND callee_name='setTint')
   OR (method='Lcom/android/systemui/statusbar/notification/row/NotificationBackgroundView;->setTint(I)V'
       AND callee_name='clearColorFilter')
ORDER BY method, callee;

-- Foreground package and fullscreen are produced in SystemUI, consumed by InCallUI.
SELECT d.entry_name, m.method_descriptor FROM class_methods m JOIN dex_files d USING (file_id)
WHERE (m.class_descriptor='Lcom/android/systemui/statusbar/policy/NetworkSpeedController;' AND m.method_name='<init>')
   OR (m.class_descriptor='Lcom/miui/systemui/util/MiuiActivityUtil;' AND m.method_name='updateTopActivity')
   OR (m.class_descriptor='Lcom/android/systemui/statusbar/StatusBarStateControllerImpl;' AND m.method_name='setSystemBarAttributes')
   OR (m.class_descriptor='Lcom/android/incallui/InCallPresenter;'
       AND m.method_name IN ('answerIncomingCall','startUi','showInCall'))
   OR (m.class_descriptor='Lcom/android/incallui/StatusBarNotifier;' AND m.method_name='cancelInCall')
ORDER BY m.method_descriptor, d.entry_name;

SELECT field_descriptor FROM class_fields
WHERE (class_descriptor='Lcom/android/systemui/statusbar/policy/NetworkSpeedController;' AND field_name='mBgHandler')
   OR (class_descriptor='Lcom/miui/systemui/util/MiuiActivityUtil;' AND field_name='mTopActivity')
   OR (class_descriptor='Lcom/android/systemui/statusbar/StatusBarStateControllerImpl;' AND field_name='mIsFullscreen')
   OR (class_descriptor='Lcom/android/incallui/InCallPresenter;' AND field_name IN ('mContext','mStatusBarNotifier'))
   OR (class_descriptor='Lcom/android/incallui/InCallPresenter$InCallState;' AND field_name='INCOMING')
ORDER BY field_descriptor;

SELECT DISTINCT method, callee FROM method_calls
WHERE method_class='Lcom/android/incallui/InCallPresenter;'
  AND method_name IN ('startUi','answerIncomingCall')
  AND callee_name IN ('answerIncomingCall','answer','showInCall')
ORDER BY method, callee;

-- Device readings run on the worker Looper provided by SystemUI.
-- Decode the factory and constructor to check the argument passed into WorkHandler.
SELECT d.entry_name, m.method_descriptor FROM class_methods m JOIN dex_files d USING (file_id)
WHERE (m.class_descriptor='Lcom/android/systemui/statusbar/policy/NetworkSpeedController_Factory;'
       AND m.method_name='newInstance')
   OR (m.class_descriptor='Lcom/android/keyguard/charge/ChargeUtils;'
       AND m.method_name IN ('<clinit>','setBatteryStatus'))
   OR m.method_descriptor='Lcom/android/keyguard/charge/MiuiBatteryStatus;->isCharging()Z'
ORDER BY m.method_descriptor, d.entry_name;

SELECT DISTINCT method, using_type, field FROM method_field_accesses
WHERE (method_class='Lcom/android/systemui/statusbar/policy/NetworkSpeedController_Factory;'
       AND method_name='get' AND field_name='bgLooperProvider')
   OR (method_class='Lcom/android/systemui/statusbar/policy/NetworkSpeedController;'
       AND method_name='<init>' AND field_name IN ('mHandler','mBgHandler'))
   OR (field='Lcom/android/keyguard/charge/ChargeUtils;->sBatteryStatus:Lcom/android/keyguard/charge/MiuiBatteryStatus;'
       AND using_type='put')
ORDER BY method, field, using_type;

-- A write through setBatteryStatus does not imply the field is ready at startup.
SELECT DISTINCT method, callee FROM method_calls
WHERE (method_class='Lcom/android/systemui/statusbar/policy/NetworkSpeedController;' AND method_name='<init>'
       AND (callee_class='Lcom/android/systemui/statusbar/policy/NetworkSpeedController$WorkHandler;'
            OR callee='Landroid/os/Looper;->getMainLooper()Landroid/os/Looper;'))
   OR callee='Lcom/android/keyguard/charge/ChargeUtils;->setBatteryStatus(Lcom/android/keyguard/charge/MiuiBatteryStatus;)V'
   OR (method='Lcom/android/keyguard/charge/MiuiBatteryStatus;->isCharging()Z'
       AND callee_name IN ('isChargingOrFull','isPluggedIn'))
ORDER BY method, callee;

-- Verify the return type against updateText. The clear path bypasses formatSpeed.
SELECT d.entry_name, m.method_descriptor, m.access_flags
FROM class_methods m JOIN dex_files d USING (file_id)
WHERE (m.class_descriptor='Lcom/android/systemui/statusbar/policy/NetworkSpeedController;'
       AND m.method_name IN ('formatSpeed','updateText','clearNetworkSpeed','getTotalByte',
                             'postUpdateNetworkSpeedDelay','updateNetworkSpeed'))
   OR (m.class_descriptor='Lcom/android/systemui/statusbar/views/NetworkSpeedView;'
       AND m.method_name IN ('setNetworkSpeed','updateNetworkSpeed'))
ORDER BY m.method_descriptor, d.entry_name;

SELECT DISTINCT method, callee FROM method_calls
WHERE (callee_class='Lcom/android/systemui/statusbar/policy/NetworkSpeedController;'
       AND callee_name IN ('-$$Nest$mupdateText','-$$Nest$smformatSpeed','-$$Nest$mupdateNetworkSpeed',
                           'updateText','formatSpeed','postUpdateNetworkSpeedDelay','clearNetworkSpeed'))
   OR (method_class='Lcom/android/systemui/statusbar/policy/NetworkSpeedController;'
       AND method_name IN ('getTotalByte','updateText','formatSpeed')
       AND callee_name IN ('getTotalRxBytes','getTotalTxBytes','setNetworkSpeedIcon','getString'))
ORDER BY method, callee;

SELECT DISTINCT method, using_type, field FROM method_field_accesses
WHERE method_class='Lcom/android/systemui/statusbar/policy/NetworkSpeedController;'
  AND method_name IN ('<init>','clearNetworkSpeed','formatSpeed','updateText')
  AND field_name IN ('mContext','EMPTY','text','networkSpeedNumber','networkSpeedUnit',
                     'network_speed_suffix','kilobyte_per_second','megabyte_per_second')
ORDER BY method, field, using_type;

-- The view receives text before controller visibility. Density changes reset its text appearance.
SELECT DISTINCT method, callee FROM method_calls
WHERE method_class='Lcom/android/systemui/statusbar/views/NetworkSpeedView;'
  AND ((method_name='applyNetworkSpeedState' AND callee_name IN ('setNetworkSpeed','setVisibilityByController'))
    OR (method_name='onDensityOrFontScaleChanged' AND callee_name='setTextAppearance'))
ORDER BY method, callee;

SELECT DISTINCT method, field FROM method_field_accesses
WHERE method_class='Lcom/android/systemui/statusbar/views/NetworkSpeedView;'
  AND method_name='onFinishInflate' AND using_type='put'
  AND field_name IN ('mNetworkSpeedNumberText','mNetworkSpeedUnitText')
ORDER BY method, field;

-- A right-hand reading needs a valid native holder even if the custom binding fails.
SELECT d.entry_name, m.method_descriptor, m.access_flags FROM class_methods m JOIN dex_files d USING (file_id)
WHERE (m.class_descriptor='Lcom/android/systemui/statusbar/phone/StatusBarIconList;'
       AND m.method_name IN ('getSlotIndex','getIcon'))
   OR (m.class_descriptor IN ('Lcom/android/systemui/statusbar/phone/StatusBarIconControllerImpl;',
                              'Lcom/android/systemui/statusbar/phone/MiuiDripLeftStatusBarIconControllerImpl;')
       AND m.method_name='setNetworkSpeedIcon')
   OR (m.class_descriptor='Lcom/android/systemui/statusbar/phone/StatusBarIconController$IconManager;'
       AND m.method_name IN ('addHolder','addNetworkSpeedIcon','onSetNetworkSpeedIcon','onRemoveIcon'))
   OR (m.class_descriptor='Lcom/android/systemui/statusbar/policy/NetworkSpeedState;' AND m.method_name='<init>')
   OR (m.class_descriptor='Lcom/android/systemui/statusbar/views/NetworkSpeedView;'
       AND m.method_name IN ('applyNetworkSpeedState','getSlot','setVisibilityByController','setBlocked'))
ORDER BY m.method_descriptor, d.entry_name;

SELECT DISTINCT method, callee FROM method_calls
WHERE (method_class='Lcom/android/systemui/statusbar/phone/StatusBarIconControllerImpl;'
       AND method_name='setNetworkSpeedIcon'
       AND callee_name IN ('getIcon','fromNetworkSpeedState','setIcon','setNetworkSpeedState','handleSet'))
   OR (method_class='Lcom/android/systemui/statusbar/phone/StatusBarIconController$IconManager;'
       AND method_name IN ('addHolder','addNetworkSpeedIcon','onSetNetworkSpeedIcon')
       AND callee_name IN ('addNetworkSpeedIcon','addView','getChildAt','applyNetworkSpeedState','setBlocked'))
   OR (method_class='Lcom/android/systemui/statusbar/phone/StatusBarIconController$DarkIconManager;'
       AND method_name IN ('onIconAdded','onRemoveIcon')
       AND callee_name IN ('addHolder','getChildAt','addDarkReceiver','removeDarkReceiver','onRemoveIcon'))
   OR (method_name IN ('setBlockList','refreshIconGroup')
       AND callee='Lcom/android/systemui/statusbar/StatusIconDisplayable;->setBlocked(Z)V')
ORDER BY method, callee;

SELECT DISTINCT method, using_type, field FROM method_field_accesses
WHERE (method_class='Lcom/android/systemui/statusbar/policy/NetworkSpeedController;'
       AND method_name='<init>' AND field_name='mStatusBarIconController')
   OR (method_class='Lcom/android/systemui/statusbar/views/NetworkSpeedView;'
       AND method_name IN ('setVisibilityByController','setBlocked','onVisibilityAggregated','updateVisibility')
       AND field_name IN ('mBlocked','mShown','mVisibleByController','mVisibilityByDisableInfo'))
   OR (method_class='Lcom/android/systemui/statusbar/phone/StatusBarIconHolder;'
       AND method_name='fromNetworkSpeedState' AND field_name IN ('mType','mNetworkSpeedState'))
ORDER BY method, field, using_type;
