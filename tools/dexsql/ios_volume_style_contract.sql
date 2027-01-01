-- One ROM per session. SystemUI owns the loader, the plugin owns the views.
SELECT d.source_path, d.entry_name, m.method_descriptor
FROM class_methods m JOIN dex_files d USING (file_id)
WHERE m.method_descriptor IN (
 'Lcom/android/systemui/shared/plugins/PluginInstance$Factory;->getClassLoader(Landroid/content/pm/ApplicationInfo;Ljava/lang/ClassLoader;)Ljava/lang/ClassLoader;',
 'Lcom/android/systemui/shared/plugins/PluginInstance;->clearClassLoader(Ljava/lang/String;)Z',
 'Lcom/android/systemui/miui/volume/MiuiVolumeDialogImpl;->initDialog()V',
 'Lcom/android/systemui/miui/volume/MiuiVolumeDialogImpl;->showH(I)V',
 'Lcom/android/systemui/miui/volume/MiuiVolumeDialogImpl;->showVolumeDialogH(I)V',
 'Lcom/android/systemui/miui/volume/MiuiVolumeDialogImpl;->dismissH(I)V',
 'Lcom/android/systemui/miui/volume/MiuiVolumeDialogImpl;->dismissDialog(I)V',
 'Lcom/android/systemui/miui/volume/MiuiVolumeDialogImpl;->destroy()V',
 'Lcom/android/systemui/miui/volume/MiuiVolumeDialogImpl;->onStateChangedH(Lcom/android/systemui/plugins/VolumeDialogController$State;)V',
 'Lcom/android/systemui/miui/volume/MiuiVolumeDialogImpl;->getImpliedLevel(Landroid/widget/SeekBar;I)I',
 'Lcom/android/systemui/miui/volume/MiuiVolumeDialogImpl$VolumeSeekBarChangeListener;->onProgressChanged(Landroid/widget/SeekBar;IZ)V',
 'Lcom/android/systemui/miui/volume/MiuiVolumeDialogImpl;->computeTimeoutH()I',
 'Lcom/android/systemui/miui/volume/MiuiVolumeDialogImpl;->updateColumnH(Lcom/android/systemui/miui/volume/MiuiVolumeDialogImpl$VolumeColumn;)V',
 'Lcom/android/systemui/miui/volume/MiuiVolumeDialogImpl;->updateTempColumnH(ZZ)V',
 'Lcom/android/systemui/miui/volume/MiuiVolumeDialogImpl;->updateExpandedH(ZZZ)V',
 'Lcom/android/systemui/miui/volume/MiuiVolumeDialogImpl;->updateDialogWindowH(Z)V',
 'Lcom/android/systemui/miui/volume/MiuiVolumeDialogImpl;->addColumn(IIIZ)V',
 'Lcom/android/systemui/miui/volume/MiuiVolumeDialogImpl;->addColumn(IIIZZ)V',
 'Lcom/android/systemui/miui/volume/MiuiVolumeDialogImpl;->startBlurAnim(FFI)V',
 'Lcom/android/systemui/miui/volume/Util;->isNotificationSingle(Landroid/content/Context;I)Z',
 'Lcom/android/systemui/miui/volume/MiuiVolumeDialogImpl;->vibrateH()V',
 'Lcom/android/systemui/miui/volume/MiuiVolumeDialogImpl$VolumeSeekBarChangeListener;->onStartTrackingTouch(Landroid/widget/SeekBar;)V',
 'Lcom/android/systemui/miui/volume/MiuiVolumeDialogImpl$VolumeSeekBarChangeListener;->onStopTrackingTouch(Landroid/widget/SeekBar;)V',
 'Lcom/android/systemui/miui/volume/MiuiVolumeDialogView;->onComputeInternalInsets(Landroid/view/ViewTreeObserver$InternalInsetsInfo;)V',
 'Lmiui/systemui/widget/VerticalSeekBar;->onDraw(Landroid/graphics/Canvas;)V',
 'Lmiui/systemui/widget/VerticalSeekBar;->drawProgress(Landroid/graphics/Canvas;)V',
 'Lmiui/systemui/widget/VerticalSeekBar;->onTouchEvent(Landroid/view/MotionEvent;)Z')
ORDER BY d.file_id, m.method_descriptor;

-- Keep descriptor types visible, including OEM variants and optional progress layers.
SELECT d.source_path, d.entry_name, f.field_descriptor
FROM class_fields f JOIN dex_files d USING (file_id)
WHERE (f.class_descriptor = 'Lcom/android/systemui/miui/volume/MiuiVolumeDialogImpl;'
       AND f.field_name IN ('mColumns', 'mIsHeadset', 'mExpanded', 'mShowing', 'mTempColumn', 'mDialogView', 'mShadowView',
                            'mActiveStream', 'mState', 'mWindow', 'mHovering', 'mAccessibilityMgr', 'mIsSafetyShowing', 'mSafetyWarning'))
   OR f.field_descriptor = 'Lcom/android/systemui/miui/volume/Util;->sIsNotificationSingle:Z'
   OR (f.class_descriptor = 'Lcom/android/systemui/miui/volume/MiuiVolumeDialogImpl$VolumeColumn;'
       AND f.field_name IN ('slider', 'view', 'icon', 'cachedIconRes', 'progressView', 'progressViewBg', 'ss',
                            'stream', 'tracking', 'anim', 'animTargetProgress'))
   OR (f.class_descriptor = 'Lcom/android/systemui/miui/volume/MiuiVolumeDialogImpl$VolumeSeekBarChangeListener;'
       AND f.field_name IN ('this$0', 'mColumn'))
   OR (f.class_descriptor = 'Lcom/android/systemui/miui/volume/MiuiVolumeDialogView;'
       AND f.field_name = 'mExpandButton')
   OR (f.class_descriptor = 'Lcom/android/systemui/plugins/VolumeDialogController$StreamState;'
       AND f.field_name IN ('routedToBluetooth', 'dynamic', 'levelMin', 'levelMax', 'level'))
ORDER BY d.file_id, f.field_descriptor;

SELECT DISTINCT d.source_path, d.entry_name, c.method, c.callee
FROM method_calls c JOIN dex_files d USING (file_id)
WHERE c.callee IN (
 'Lcom/android/systemui/shared/plugins/PluginInstance;->clearClassLoader(Ljava/lang/String;)Z',
 'Lcom/android/systemui/shared/plugins/PluginInstance$Factory;->getClassLoader(Landroid/content/pm/ApplicationInfo;Ljava/lang/ClassLoader;)Ljava/lang/ClassLoader;',
 'Lcom/android/systemui/miui/volume/MiuiVolumeDialogImpl;->showVolumeDialogH(I)V',
 'Lcom/android/systemui/miui/volume/MiuiVolumeDialogImpl;->updateDialogWindowH(Z)V',
 'Lcom/android/systemui/miui/volume/MiuiVolumeDialogImpl;->addColumn(IIIZ)V',
 'Lcom/android/systemui/miui/volume/MiuiVolumeDialogImpl;->addColumn(IIIZZ)V',
 'Lcom/android/systemui/miui/volume/Util;->isNotificationSingle(Landroid/content/Context;I)Z',
 'Lcom/android/systemui/miui/volume/MiuiVolumeDialogImpl;->updateColumnH(Lcom/android/systemui/miui/volume/MiuiVolumeDialogImpl$VolumeColumn;)V',
 'Lcom/android/systemui/miui/volume/MiuiVolumeDialogImpl;->updateTempColumnH(ZZ)V',
 'Lcom/android/systemui/miui/volume/MiuiVolumeDialogImpl;->updateExpandedH(ZZZ)V',
 'Lcom/android/systemui/miui/volume/MiuiVolumeDialogImpl;->updateColumnsSizeH(Landroid/view/View;)V')
   OR (c.method_class = 'Lcom/android/systemui/miui/volume/MiuiVolumeDialogImpl;'
       AND c.method_name IN ('dismissH', 'showVolumeDialogH', 'onStateChangedH')
       AND c.callee_name IN ('dismissDialog', 'getActiveColumn', 'updateVolumeColumnH'))
   OR (c.method = 'Lcom/android/systemui/miui/volume/MiuiVolumeDialogImpl;->updateDialogWindowH(Z)V'
       AND c.callee_name IN ('setDimAmount', 'clearFlags', 'addFlags', 'startBlurAnim'))
   OR (c.method IN (
 'Lcom/android/systemui/miui/volume/MiuiVolumeDialogImpl;->updateColumnH(Lcom/android/systemui/miui/volume/MiuiVolumeDialogImpl$VolumeColumn;)V',
 'Lcom/android/systemui/miui/volume/MiuiVolumeDialogImpl;->updateTempColumnH(ZZ)V')
       AND c.callee_name IN ('setVisOrGone', 'setBackgroundResource', 'updateVolumeColumnH', 'updateTempColumnW'))
   OR (c.method = 'Lcom/android/systemui/miui/volume/MiuiVolumeDialogView;->onComputeInternalInsets(Landroid/view/ViewTreeObserver$InternalInsetsInfo;)V'
       AND c.callee_name IN ('isExpanded', 'getRotation', 'getLocationOnScreen', 'getLocationInWindow',
                             'getLeft', 'getTop', 'setTouchableInsets', 'set'))
ORDER BY d.source_path, d.entry_name, c.method, c.callee;

-- Layout and animation may read the native notification flag without calling the getter.
SELECT DISTINCT d.source_path, d.entry_name, a.method, a.using_type
FROM method_field_accesses a JOIN dex_files d USING (file_id)
WHERE a.field = 'Lcom/android/systemui/miui/volume/Util;->sIsNotificationSingle:Z'
ORDER BY d.source_path, d.entry_name, a.method, a.using_type;
