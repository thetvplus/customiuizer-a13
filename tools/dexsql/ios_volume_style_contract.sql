-- Open SystemUI and MIUISystemUIPlugin from one ROM. The two loaders own different classes.
SELECT file_id, source_path, entry_name FROM dex_files ORDER BY file_id;

SELECT file_id, method_descriptor FROM class_methods
WHERE (class_descriptor = 'Lcom/android/systemui/shared/plugins/PluginInstance$Factory;'
       AND method_name = 'getClassLoader')
   OR (class_descriptor = 'Lcom/android/systemui/miui/volume/MiuiVolumeDialogImpl;'
       AND method_name IN ('initDialog', 'showH', 'computeTimeoutH', 'updateColumnH', 'updateDialogWindowH',
                           'addColumn', 'startBlurAnim', 'vibrateH'))
   OR (class_descriptor = 'Lcom/android/systemui/miui/volume/MiuiVolumeDialogImpl$VolumeSeekBarChangeListener;'
       AND method_name IN ('onStartTrackingTouch', 'onStopTrackingTouch'))
   OR (class_descriptor = 'Lmiui/systemui/widget/VerticalSeekBar;'
       AND method_name IN ('onDraw', 'drawProgress', 'onTouchEvent'))
ORDER BY method_descriptor;

SELECT file_id, field_descriptor FROM class_fields
WHERE (class_descriptor = 'Lcom/android/systemui/miui/volume/MiuiVolumeDialogImpl;'
       AND field_name IN ('mColumns', 'mExpanded', 'mHovering', 'mAccessibilityMgr', 'mIsSafetyShowing', 'mSafetyWarning'))
   OR (class_descriptor = 'Lcom/android/systemui/miui/volume/MiuiVolumeDialogImpl$VolumeColumn;'
       AND field_name IN ('slider', 'view', 'icon'))
ORDER BY field_descriptor;

SELECT DISTINCT file_id, method, callee FROM method_calls
WHERE callee IN (
 'Lcom/android/systemui/shared/plugins/PluginInstance;->clearClassLoader(Ljava/lang/String;)Z',
 'Lcom/android/systemui/shared/plugins/PluginInstance$Factory;->getClassLoader(Landroid/content/pm/ApplicationInfo;Ljava/lang/ClassLoader;)Ljava/lang/ClassLoader;',
 'Lcom/android/systemui/miui/volume/MiuiVolumeDialogImpl;->updateColumnH(Lcom/android/systemui/miui/volume/MiuiVolumeDialogImpl$VolumeColumn;)V')
ORDER BY callee, method;
