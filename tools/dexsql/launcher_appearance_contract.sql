-- Launcher icon labels, HotSeats and horizontal recents.
SELECT d.source_path, d.entry_name, m.method_descriptor
FROM class_methods m JOIN dex_files d USING (file_id)
WHERE m.method_descriptor IN (
 'Lcom/miui/home/launcher/Launcher$PerformLaunchAction;->run()V',
 'Lcom/miui/home/recents/QuickstepAppTransitionManagerImpl;->hasControlRemoteAppTransitionPermission()Z',
 'Lcom/miui/home/recents/views/RecentsContainer;->onAttachedToWindow()V',
 'Lcom/miui/home/recents/views/RecentsContainer;->onDetachedFromWindow()V',
 'Lcom/miui/home/recents/views/RecentsContainer;->dismissRecentsToLaunchTargetTaskOrHome(Ljava/lang/String;Z)V',
 'Lcom/miui/home/recents/views/TaskView;->getBasePackageName()Ljava/lang/String;',
 'Lcom/miui/home/recents/views/TaskView;->getActivityOptions(Lcom/miui/home/launcher/Launcher;ZZ)Landroid/app/ActivityOptions;',
 'Lcom/android/systemui/shared/recents/system/ActivityManagerWrapper;->needRemoveTask(Lcom/android/systemui/shared/recents/model/GroupedRecentTaskInfoCompat;)Z',
 'Lcom/android/systemui/shared/recents/model/TaskStack;->getStackTasks()Ljava/util/ArrayList;',
 'Lcom/android/systemui/shared/recents/utilities/AnimationProps;->apply(ILandroid/animation/ValueAnimator;)Landroid/animation/ValueAnimator;',
 'Lcom/android/systemui/shared/recents/utilities/AnimationProps;->isImmediate()Z',
 'Lcom/miui/home/launcher/DragController;->endDrag()V',
 'Lcom/miui/home/launcher/ItemIcon;->onFinishInflate()V',
 'Lcom/miui/home/launcher/ItemInfo;->isApplicatoin()Z',
 'Lcom/miui/home/launcher/ShortcutIcon;->createShortcutIcon(ILcom/miui/home/launcher/Launcher;Landroid/view/ViewGroup;)Lcom/miui/home/launcher/ShortcutIcon;',
 'Lcom/miui/home/launcher/ShortcutIcon;->fromXml(ILcom/miui/home/launcher/Launcher;Landroid/view/ViewGroup;Lcom/miui/home/launcher/ShortcutInfo;)Lcom/miui/home/launcher/ShortcutIcon;',
 'Lcom/miui/home/launcher/ShortcutIcon;->fromXml(Lcom/miui/home/launcher/Launcher;Landroid/view/ViewGroup;Lcom/miui/home/launcher/ShortcutInfo;)Lcom/miui/home/launcher/ShortcutIcon;',
 'Lcom/miui/home/launcher/ShortcutInfo;->getComponentName()Landroid/content/ComponentName;',
 'Lcom/miui/home/launcher/ShortcutInfo;->getTitle(Landroid/content/Context;)Ljava/lang/CharSequence;',
 'Lcom/miui/home/launcher/ShortcutInfo;->updateBuddyIconView(Lcom/miui/home/launcher/Launcher;)V',
 'Lcom/miui/home/launcher/WallpaperUtils;->getIconTitleShadowColor()I',
 'Lcom/miui/home/launcher/WallpaperUtils;->getTitleShadowColor(I)I',
 'Lcom/miui/home/launcher/common/Utilities;->adaptTitleStyleToWallpaper(Landroid/content/Context;Landroid/widget/TextView;II)V',
 'Lcom/miui/home/launcher/Launcher;->getStateManager()Lcom/miui/home/launcher/LauncherStateManager;',
 'Lcom/miui/home/launcher/Launcher;->setScreenContentAlpha(F)V',
 'Lcom/miui/home/launcher/Launcher;->showBottomAreaEditPanelIfNeed(Landroid/view/View;Z)V',
 'Lcom/miui/home/launcher/hotseats/HotSeats;->getUserPresentAnimationChildList()Ljava/util/List;',
 'Lcom/miui/home/launcher/hotseats/HotSeats;->onMeasure(II)V',
 'Lcom/miui/home/launcher/hotseats/HotSeats;->onWallpaperColorChanged()V',
 'Lcom/miui/home/launcher/hotseats/HotSeats;->setScaleY(F)V',
 'Lcom/miui/home/launcher/hotseats/HotSeats;->setTranslationX(F)V',
 'Lcom/miui/home/launcher/hotseats/HotSeats;->setTranslationY(F)V',
 'Lcom/miui/home/launcher/hotseats/HotSeats;->updateContent()V',
 'Lcom/miui/home/launcher/hotseats/HotSeatsScreenViewContent;->onLayout(ZIIII)V',
 'Lcom/miui/home/recents/OverviewState;->onExitState(Lcom/miui/home/launcher/Launcher;)V',
 'Lcom/miui/home/recents/OverviewState;->onStateEnabled(Lcom/miui/home/launcher/Launcher;)V',
 'Lcom/miui/home/recents/views/TaskStackLayoutAlgorithm;->getTaskViewTransform(IFLcom/miui/home/recents/views/TaskViewTransform;)V',
 'Lcom/miui/home/recents/views/TaskStackLayoutAlgorithm;->getTaskViewTransform(Lcom/android/systemui/shared/recents/model/Task;FLcom/miui/home/recents/views/TaskViewTransform;)Lcom/miui/home/recents/views/TaskViewTransform;',
 'Lcom/miui/home/recents/views/TaskStackLayoutAlgorithm;->getTaskViewWithoutHeaderRectF(IF)Landroid/graphics/RectF;',
 'Lcom/miui/home/recents/views/TaskStackLayoutAlgorithm;->getTaskViewWithoutHeaderRectF(Lcom/android/systemui/shared/recents/model/Task;F)Landroid/graphics/RectF;',
 'Lcom/miui/home/recents/views/TaskStackLayoutAlgorithm;->getXForDeltaP(FF)I',
 'Lcom/miui/home/recents/views/TaskStackView;->getChildViewForTask(Lcom/android/systemui/shared/recents/model/Task;)Lcom/miui/home/recents/views/TaskView;',
 'Lcom/miui/home/recents/views/TaskStackView;->getStack()Lcom/android/systemui/shared/recents/model/TaskStack;',
 'Lcom/miui/home/recents/views/TaskStackView;->getTaskViews()Ljava/util/List;',
 'Lcom/miui/home/recents/views/TaskStackView;->isIgnoredTask(Lcom/android/systemui/shared/recents/model/Task;)Z',
 'Lcom/miui/home/recents/views/TaskStackView;->isTouchPointInView(FFLcom/miui/home/recents/views/TaskView;)Z',
 'Lcom/miui/home/recents/views/TaskStackViewTouchHandler;->findViewAtPoint(FF)Lcom/miui/home/recents/views/TaskView;',
 'Lcom/miui/home/recents/views/TaskStackViewsAlgorithmHorizontal;->calculateStackScroll([I[I)F',
 'Lcom/miui/home/recents/views/TaskStackViewsAlgorithmHorizontal;->getTaskViewTransform(IFLcom/miui/home/recents/views/TaskViewTransform;)V',
 'Lcom/miui/home/recents/views/TaskView;->getIgnoreTranslationWhenFindTouchView()Z',
 'Lcom/miui/home/recents/views/TaskView;->getTask()Lcom/android/systemui/shared/recents/model/Task;',
 'Lcom/miui/home/recents/views/TaskView;->setTouchEnabled(Z)V',
 'Lcom/miui/home/recents/views/TaskViewTransform;->applyToTaskView(Lcom/miui/home/recents/views/TaskView;Ljava/util/ArrayList;Lcom/android/systemui/shared/recents/utilities/AnimationProps;Z)V',
 'Lcom/miui/home/recents/views/TaskViewTransform;->reset()V',
 'Lcom/miui/home/recents/views/TaskViewTransform;->reset(Lcom/miui/home/recents/views/TaskView;)V')
ORDER BY d.source_path, d.entry_name, m.method_descriptor;

SELECT d.source_path, d.entry_name, m.field_descriptor
FROM class_fields m JOIN dex_files d USING (file_id)
WHERE m.field_descriptor IN (
 'Lcom/miui/home/launcher/Launcher;->mAppTransitionManager:Lcom/miui/home/recents/LauncherAppTransitionManager;',
 'Lcom/miui/home/launcher/Launcher$PerformLaunchAction;->this$0:Lcom/miui/home/launcher/Launcher;',
 'Lcom/miui/home/launcher/Launcher$PerformLaunchAction;->mIntent:Landroid/content/Intent;',
 'Lcom/android/systemui/shared/recents/model/GroupedRecentTaskInfoCompat;->mMainTaskInfo:Landroid/app/ActivityManager$RecentTaskInfo;',
 'Lcom/miui/home/launcher/DragController;->mDragging:Z',
 'Lcom/miui/home/launcher/DragController;->mLauncher:Lcom/miui/home/launcher/Launcher;',
 'Lcom/miui/home/launcher/ItemIcon;->mIconImageView:Lcom/miui/home/launcher/LauncherIconImageView;',
 'Lcom/miui/home/launcher/ItemIcon;->mIsHideTitle:Z',
 'Lcom/miui/home/launcher/ItemIcon;->mTitle:Lcom/miui/home/launcher/TitleTextView;',
 'Lcom/miui/home/launcher/ItemIcon;->mTitleContainer:Lcom/miui/home/launcher/ItemIconTitleContainer;',
 'Lcom/miui/home/launcher/ItemInfo;->user:Landroid/os/UserHandle;',
 'Lcom/miui/home/launcher/Launcher;->mAllLoadedShortcut:Ljava/util/HashSet;',
 'Lcom/miui/home/launcher/Launcher;->mDragController:Lcom/miui/home/launcher/DragController;',
 'Lcom/miui/home/launcher/Launcher;->mHotSeats:Lcom/miui/home/launcher/hotseats/HotSeats;',
 'Lcom/miui/home/launcher/hotseats/HotSeats;->mContent:Lcom/miui/home/launcher/hotseats/HotSeatsContent;',
 'Lcom/miui/home/launcher/hotseats/HotSeats;->mDragController:Lcom/miui/home/launcher/DragController;',
 'Lcom/miui/home/launcher/hotseats/HotSeats;->mLauncher:Lcom/miui/home/launcher/Launcher;',
 'Lcom/miui/home/recents/views/TaskStackLayoutAlgorithm;->mContext:Landroid/content/Context;',
 'Lcom/miui/home/recents/views/TaskStackLayoutAlgorithm;->mHorizontalGap:F',
 'Lcom/miui/home/recents/views/TaskStackLayoutAlgorithm;->mNumStackTasks:I',
 'Lcom/miui/home/recents/views/TaskStackLayoutAlgorithm;->mRecentsTaskViewHeaderHeight:I',
 'Lcom/miui/home/recents/views/TaskStackLayoutAlgorithm;->mTaskViewRectF:Landroid/graphics/RectF;',
 'Lcom/miui/home/recents/views/TaskStackLayoutAlgorithm;->mVisualRotationSystemInsets:Landroid/graphics/Rect;',
 'Lcom/miui/home/recents/views/TaskStackLayoutAlgorithm;->mWindowRect:Landroid/graphics/Rect;',
 'Lcom/miui/home/recents/views/TaskStackView;->mLayoutAlgorithm:Lcom/miui/home/recents/views/TaskStackLayoutAlgorithm;',
 'Lcom/miui/home/recents/views/TaskStackViewTouchHandler;->mTaskStackView:Lcom/miui/home/recents/views/TaskStackView;',
 'Lcom/miui/home/recents/views/TaskViewTransform;->rect:Landroid/graphics/RectF;',
 'Lcom/miui/home/recents/views/TaskViewTransform;->scale:F',
 'Lcom/miui/home/recents/views/TaskViewTransform;->translationZ:F',
 'Lcom/miui/home/recents/views/TaskViewTransform;->visible:Z')
ORDER BY d.source_path, d.entry_name, m.field_descriptor;

-- Verify the caller paths and which task list the launcher actually searches.
SELECT DISTINCT d.source_path, d.entry_name, c.method, c.callee
FROM method_calls c JOIN dex_files d USING (file_id)
WHERE c.callee IN (
 'Lcom/miui/home/launcher/hotseats/HotSeats;->updateContent()V',
 'Lcom/miui/home/recents/views/TaskViewTransform;->applyToTaskView(Lcom/miui/home/recents/views/TaskView;Ljava/util/ArrayList;Lcom/android/systemui/shared/recents/utilities/AnimationProps;Z)V',
 'Lcom/miui/home/recents/views/TaskStackViewTouchHandler;->findViewAtPoint(FF)Lcom/miui/home/recents/views/TaskView;')
   OR (c.method LIKE 'Lcom/miui/home/launcher/ShortcutIcon;->fromXml(%' AND c.callee_name = 'fromXml')
   OR (c.method LIKE 'Lcom/miui/home/launcher/ShortcutInfo;->%' AND c.callee_name = 'getTitle')
   OR (c.method IN (
 'Lcom/miui/home/recents/views/TaskStackViewTouchHandler;->findViewAtPoint(FF)Lcom/miui/home/recents/views/TaskView;',
 'Lcom/miui/home/recents/views/TaskStackView;->getChildViewForTask(Lcom/android/systemui/shared/recents/model/Task;)Lcom/miui/home/recents/views/TaskView;')
       AND c.callee_name IN ('getStack', 'getStackTasks', 'getChildViewForTask', 'getTaskViews', 'getTask', 'isTouchPointInView'))
ORDER BY d.source_path, d.entry_name, c.method, c.callee;

-- Decode these methods to distinguish display, identity and database reads.
SELECT DISTINCT d.source_path, d.entry_name, a.method, a.field
FROM method_field_accesses a JOIN dex_files d USING (file_id)
WHERE a.field = 'Lcom/miui/home/launcher/ShortcutInfo;->mLabel:Ljava/lang/CharSequence;'
  AND a.using_type = 'get' AND a.method_name IN ('getTitle', 'onAddToDatabase')
ORDER BY d.source_path, d.entry_name, a.method;

-- Check vertical layout and drag interpolation before treating positive Z as a Deck card.
SELECT DISTINCT d.source_path, d.entry_name, a.method, a.field
FROM method_field_accesses a JOIN dex_files d USING (file_id)
WHERE a.field = 'Lcom/miui/home/recents/views/TaskViewTransform;->translationZ:F'
  AND a.using_type = 'put' AND a.method_name NOT IN ('<init>', 'reset', 'copyFrom', 'fillIn')
ORDER BY d.source_path, d.entry_name, a.method;

-- Decode the caller to check which list is filtered, then confirm the fallback for a missing top activity.
SELECT d.entry_name, c.method, c.ordinal, c.callee
FROM method_calls c JOIN dex_files d USING (file_id)
WHERE c.method_class = 'Lcom/android/systemui/shared/recents/system/ActivityManagerWrapper;'
  AND c.method_name = 'getRecentTasksForceIncludingTaskIdIfValid'
  AND c.callee_name IN ('needRemoveTask', 'remove')
ORDER BY c.method, c.ordinal;

SELECT DISTINCT d.entry_name, a.method, a.field
FROM method_field_accesses a JOIN dex_files d USING (file_id)
WHERE a.method_class = 'Lcom/android/systemui/shared/recents/system/ActivityManagerWrapper;'
  AND a.method_name = 'needRemoveTask'
  AND a.field IN ('Landroid/app/ActivityManager$RecentTaskInfo;->topActivity:Landroid/content/ComponentName;',
                  'Landroid/app/ActivityManager$RecentTaskInfo;->baseIntent:Landroid/content/Intent;')
ORDER BY a.method, a.field;

-- Verify the shortcut's synchronous transition and all three branches of the recent task options.
SELECT d.entry_name, c.method, c.ordinal, c.callee
FROM method_calls c JOIN dex_files d USING (file_id)
WHERE (c.method = 'Lcom/miui/home/recents/views/TaskView;->getActivityOptions(Lcom/miui/home/launcher/Launcher;ZZ)Landroid/app/ActivityOptions;'
       AND c.callee_name IN ('getActivityLaunchOptions', 'makeCustomAnimation'))
   OR (c.method = 'Lcom/miui/home/launcher/Launcher$PerformLaunchAction;->run()V'
       AND c.callee_name = 'startActivity')
   OR (c.method = 'Lcom/miui/home/launcher/Launcher;->startActivity(Landroid/content/Intent;Ljava/lang/Object;Landroid/view/View;)V'
       AND c.callee_name = 'getActivityLaunchOptions')
   OR (c.method_class = 'Lcom/miui/home/recents/QuickstepAppTransitionManagerImpl;'
       AND c.method_name = 'getActivityLaunchOptions' AND c.callee_name = 'hasControlRemoteAppTransitionPermission')
ORDER BY c.method, c.ordinal;
