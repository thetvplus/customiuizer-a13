-- SDK 33. Run separately on services, miui-services, SystemUI and Settings.
-- Check default-display rotation and the foreground user before interpreting the call sites.
SELECT d.entry_name, m.method_descriptor
FROM class_methods m JOIN dex_files d USING (file_id)
WHERE (m.class_descriptor='Lcom/android/server/am/ActivityManagerService;' AND m.method_name='getCurrentUserId')
   OR (m.class_descriptor='Lcom/android/server/am/UserController;' AND m.method_name='getCurrentUserIdChecked')
   OR (m.class_descriptor='Lcom/android/server/wm/WindowManagerService;'
       AND m.method_name IN ('isRotationFrozen','freezeRotation','thawRotation',
                             'isDisplayRotationFrozen','freezeDisplayRotation','thawDisplayRotation'))
   OR (m.class_descriptor='Lcom/android/server/wm/DisplayRotation;'
       AND m.method_name IN ('isRotationFrozen','freezeRotation','thawRotation','setUserRotation'))
   OR (m.class_descriptor='Lcom/android/server/audio/AudioService;'
       AND m.method_name IN ('getRingerModeExternal','setRingerModeExternal','setRingerMode'))
   OR (m.class_descriptor='Lcom/android/server/display/color/ColorDisplayService;'
       AND m.method_name='isAccessiblityInversionEnabled')
   OR (m.class_descriptor='Lcom/android/server/display/DisplayPowerControllerImpl;'
       AND m.method_name IN ('updateAutoBrightnessMode','updateColorInversionEnabled'))
   OR (m.class_descriptor='Lcom/android/settings/accessibility/ToggleColorInversionPreferenceFragment;'
       AND m.method_name='handleToggleInversionPreferenceChange')
   OR (m.class_descriptor IN ('Lcom/android/systemui/qs/tiles/AutoBrightnessTile;',
                              'Lcom/android/systemui/qs/tiles/MiuiRotationLockTile;') AND m.method_name='handleClick')
   OR (m.class_descriptor='Lcom/android/systemui/controlcenter/policy/AutoBrightnessController;'
       AND m.method_name='toggleAutoBrightness')
ORDER BY d.entry_name, m.method_descriptor;

-- Decode these methods to verify user IDs, rotation angles and the order of the display effects.
SELECT DISTINCT method, callee FROM method_calls
WHERE (method_class='Lcom/android/server/am/ActivityManagerService;' AND method_name='getCurrentUserId'
       AND callee_name='getCurrentUserIdChecked')
   OR (method_class='Lcom/android/server/wm/WindowManagerService;'
       AND method_name IN ('isRotationFrozen','freezeRotation','thawRotation',
                           'isDisplayRotationFrozen','freezeDisplayRotation','thawDisplayRotation')
       AND callee_name IN ('checkCallingPermission','isDisplayRotationFrozen','freezeDisplayRotation',
                           'thawDisplayRotation','isRotationFrozen','freezeRotation','thawRotation'))
   OR (method_class='Lcom/android/server/wm/DisplayRotation;'
       AND method_name IN ('isRotationFrozen','freezeRotation','thawRotation','setUserRotation')
       AND callee_name IN ('getIntForUser','putIntForUser','setUserRotation'))
   OR (method_class='Lcom/android/server/audio/AudioService;' AND method_name IN ('setRingerModeExternal','setRingerMode')
       AND callee_name IN ('wouldToggleZenMode','isNotificationPolicyAccessGrantedForPackage','setRingerMode',
                           'setRingerModeExt','setRingerModeInt','onSetRingerModeExternal'))
   OR (method_class='Lcom/android/server/display/color/ColorDisplayService;'
       AND method_name='isAccessiblityInversionEnabled' AND callee_name='getIntForUser')
   OR (method_class='Lcom/android/server/display/DisplayPowerControllerImpl;'
       AND method_name IN ('updateAutoBrightnessMode','updateColorInversionEnabled') AND callee_name='getIntForUser')
   OR (method_class='Lcom/android/settings/accessibility/ToggleColorInversionPreferenceFragment;'
       AND method_name='handleToggleInversionPreferenceChange' AND callee_name IN ('getInstance','setScreenEffect','putInt'))
   OR (method_class='Lcom/android/systemui/qs/tiles/MiuiRotationLockTile;'
       AND method_name='handleClick' AND callee_name='setRotationLockedAtAngle')
   OR (method_class IN ('Lcom/android/systemui/qs/tiles/AutoBrightnessTile;',
                        'Lcom/android/systemui/controlcenter/policy/AutoBrightnessController;',
                        'Lcom/android/systemui/controlcenter/policy/AutoBrightnessController$toggleAutoBrightness$1;')
       AND method_name IN ('handleClick','queryAutoBrightnessStatus','updateAutoBrightness','invoke')
       AND callee_name IN ('getIntForUser','putIntForUser','toggleAutoBrightness','getUserId'))
ORDER BY method, callee;

-- A void ringer call can be ignored or adjusted. Check hardware and audio policy branches.
SELECT DISTINCT method, using_type, field FROM method_field_accesses
WHERE (method_class='Lcom/android/server/audio/AudioService;' AND method_name='setRingerMode'
       AND field_name IN ('mHasVibrator','mUseFixedVolume','mIsSingleVolume'))
   OR (method_class='Lcom/android/server/wm/DisplayRotation;' AND method_name='freezeRotation' AND field_name='mRotation')
   OR (method_class='Lcom/android/systemui/qs/tiles/AutoBrightnessTile;'
       AND method_name IN ('handleClick','queryAutoBrightnessStatus') AND field_name='mCurrentUserId')
   OR (method_class='Lcom/android/settings/accessibility/ToggleColorInversionPreferenceFragment;'
       AND method_name='handleToggleInversionPreferenceChange' AND field_name='SCREEN_EFFECT_CONFLICT')
ORDER BY method, using_type, field;
