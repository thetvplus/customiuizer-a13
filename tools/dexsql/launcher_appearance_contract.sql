-- MIUI Home owns both HotSeats and the horizontal recents layout.
SELECT file_id, source_path, entry_name FROM dex_files ORDER BY file_id;

SELECT file_id, method_descriptor FROM class_methods
WHERE (class_descriptor = 'Lcom/miui/home/launcher/hotseats/HotSeats;'
       AND method_name IN ('onMeasure', 'onWallpaperColorChanged', 'getUserPresentAnimationChildList',
                           'updateContent', 'setTranslationX', 'setTranslationY', 'setScaleY'))
   OR (class_descriptor = 'Lcom/miui/home/launcher/hotseats/HotSeatsScreenViewContent;' AND method_name = 'onLayout')
   OR (class_descriptor = 'Lcom/miui/home/launcher/Launcher;'
       AND method_name IN ('getStateManager', 'setScreenContentAlpha', 'showBottomAreaEditPanelIfNeed'))
   OR (class_descriptor = 'Lcom/miui/home/launcher/DragController;' AND method_name = 'endDrag')
   OR (class_descriptor = 'Lcom/miui/home/recents/OverviewState;' AND method_name IN ('onStateEnabled', 'onExitState'))
   OR (class_descriptor = 'Lcom/miui/home/recents/views/TaskStackViewsAlgorithmHorizontal;'
       AND method_name IN ('getTaskViewTransform', 'calculateStackScroll'))
   OR (class_descriptor = 'Lcom/miui/home/recents/views/TaskStackLayoutAlgorithm;'
       AND method_name IN ('getTaskViewWithoutHeaderRectF', 'getXForDeltaP'))
   OR (class_descriptor = 'Lcom/miui/home/recents/views/TaskViewTransform;' AND method_name = 'applyToTaskView')
   OR (class_descriptor = 'Lcom/miui/home/recents/views/TaskStackViewTouchHandler;' AND method_name = 'findViewAtPoint')
   OR (class_descriptor = 'Lcom/miui/home/recents/views/TaskStackView;' AND method_name = 'isTouchPointInView')
   OR (class_descriptor = 'Lcom/miui/home/recents/views/TaskView;' AND method_name = 'getIgnoreTranslationWhenFindTouchView')
   OR (class_descriptor = 'Lcom/android/systemui/shared/recents/utilities/AnimationProps;'
       AND method_name IN ('apply', 'isImmediate'))
ORDER BY method_descriptor;

SELECT file_id, field_descriptor FROM class_fields
WHERE (class_descriptor IN ('Lcom/miui/home/launcher/hotseats/HotSeats;', 'Lcom/miui/home/launcher/ItemIcon;',
                            'Lcom/miui/home/launcher/Launcher;', 'Lcom/miui/home/launcher/DragController;')
       AND field_name IN ('mHotSeats', 'mContent', 'mDragController', 'mLauncher', 'mDragging',
                          'mIconImageView', 'mTitleContainer', 'mIsHideTitle'))
   OR (class_descriptor = 'Lcom/miui/home/recents/views/TaskStackLayoutAlgorithm;'
       AND field_name IN ('mContext', 'mTaskViewRectF', 'mWindowRect', 'mVisualRotationSystemInsets',
                          'mHorizontalGap', 'mRecentsTaskViewHeaderHeight', 'mNumStackTasks'))
   OR (class_descriptor = 'Lcom/miui/home/recents/views/TaskViewTransform;'
       AND field_name IN ('rect', 'scale', 'visible', 'translationZ'))
   OR (class_descriptor = 'Lcom/miui/home/recents/views/TaskStackView;' AND field_name = 'mLayoutAlgorithm')
   OR (class_descriptor = 'Lcom/miui/home/recents/views/TaskStackViewTouchHandler;' AND field_name = 'mTaskStackView')
ORDER BY field_descriptor;

SELECT DISTINCT file_id, method, callee FROM method_calls
WHERE callee IN ('Lcom/miui/home/launcher/hotseats/HotSeats;->updateContent()V',
 'Lcom/miui/home/recents/views/TaskViewTransform;->applyToTaskView(Lcom/miui/home/recents/views/TaskView;Ljava/util/ArrayList;Lcom/android/systemui/shared/recents/utilities/AnimationProps;Z)V')
ORDER BY callee, method;

-- Check that vertical recents resets Z and that drag interpolation uses the host transforms.
SELECT DISTINCT file_id, method, field FROM method_field_accesses
WHERE field = 'Lcom/miui/home/recents/views/TaskViewTransform;->translationZ:F'
  AND using_type = 'put' AND method_name NOT IN ('<init>', 'reset', 'copyFrom', 'fillIn')
ORDER BY method;
