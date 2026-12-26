-- Notification clicks: compare definitions in MiuiSystemUI, framework and miui-framework separately.
SELECT d.source_path, d.entry_name, m.descriptor
FROM methods m JOIN dex_files d USING (file_id)
WHERE m.method_kind IS NOT NULL AND (
  (m.class_descriptor IN ('Landroid/service/notification/StatusBarNotification;',
                          'Lcom/android/systemui/statusbar/notification/ExpandedNotification;')
   AND m.name IN ('getPackageName', 'getOpPkg', 'isSubstituteNotification'))
  OR (m.class_descriptor = 'Lcom/android/systemui/statusbar/phone/MiuiStatusBarNotificationActivityStarter;'
      AND m.name = 'startNotificationIntent')
  OR (m.class_descriptor = 'Lcom/android/systemui/statusbar/notification/row/ExpandableNotificationRow;'
      AND m.name IN ('getEntry', 'isRemoved'))
  OR (m.class_descriptor = 'Lcom/android/systemui/statusbar/policy/KeyguardStateController;' AND m.name = 'isShowing')
  OR (m.class_descriptor = 'Lcom/android/systemui/statusbar/NotificationLockscreenUserManager;' AND m.name = 'getCurrentUserId')
  OR (m.class_descriptor = 'Landroid/util/MiuiMultiWindowUtils;'
      AND m.descriptor IN ('Landroid/util/MiuiMultiWindowUtils;->getActivityOptions(Landroid/content/Context;Ljava/lang/String;)Landroid/app/ActivityOptions;',
                           'Landroid/util/MiuiMultiWindowUtils;->getActivityOptions(Landroid/content/Context;Ljava/lang/String;ZZ)Landroid/app/ActivityOptions;'))
) ORDER BY d.source_path, d.entry_name, m.descriptor;

-- Check owner and field types, including inherited starter state.
SELECT d.source_path, d.entry_name, f.field_descriptor
FROM class_fields f JOIN dex_files d USING (file_id)
WHERE (f.class_descriptor IN ('Lcom/android/systemui/statusbar/phone/StatusBarNotificationActivityStarter;',
                              'Lcom/android/systemui/statusbar/phone/MiuiStatusBarNotificationActivityStarter;')
       AND f.field_name IN ('mContext', 'mKeyguardStateController', 'mIsCollapsingToShowActivityOverLockscreen', 'mLockscreenUserManager'))
   OR (f.class_descriptor = 'Lcom/android/systemui/statusbar/notification/collection/NotificationEntry;'
       AND f.field_name = 'mSbn')
   OR (f.class_descriptor IN ('Landroid/service/notification/StatusBarNotification;',
                              'Lcom/android/systemui/statusbar/notification/ExpandedNotification;')
       AND f.field_name = 'mPkgName')
ORDER BY d.source_path, d.entry_name, f.field_descriptor;

-- MiuiSystemUI.apk: confirm synchronous option lookup, fill-in intent delivery and the separate menu path.
SELECT DISTINCT d.source_path, d.entry_name, method, callee
FROM method_calls JOIN dex_files d USING (file_id)
WHERE (method_class = 'Lcom/android/systemui/statusbar/phone/StatusBarNotificationActivityStarter;'
       AND method_name = 'handleNotificationClickAfterPanelCollapsed' AND callee_name = 'startNotificationIntent')
   OR ((method_class = 'Lcom/android/systemui/statusbar/phone/MiuiStatusBarNotificationActivityStarter;'
        AND method_name = 'startNotificationIntent'
        OR method_class = 'Lcom/android/systemui/statusbar/notification/policy/AppMiniWindowManager;'
        AND method_name = 'launchMiniWindowActivity')
       AND callee_name IN ('getActivityOptions', 'send', 'initializeMiniWindowIntent'))
ORDER BY d.source_path, d.entry_name, method, callee;

-- services.jar: the share preference only needs the Request overload.
SELECT d.source_path, d.entry_name, m.descriptor
FROM methods m JOIN dex_files d USING (file_id)
WHERE m.method_kind IS NOT NULL AND m.class_descriptor = 'Lcom/android/server/wm/ActivityStarter;'
  AND m.name IN ('executeRequest', 'setActivityOptions')
ORDER BY d.source_path, d.entry_name, m.descriptor;
