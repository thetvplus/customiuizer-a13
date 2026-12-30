-- Run per host. A reference alone does not establish that a hook can be installed.
SELECT d.entry_name, m.method_descriptor, m.access_flags
FROM class_methods m JOIN dex_files d USING (file_id)
WHERE (m.class_descriptor, m.method_name) IN (
    ('Lcom/miui/home/launcher/animate/SpringAnimator;', 'getSpringForce'),
    ('Lcom/miui/home/recents/util/RectFSpringAnim;', 'initAllAnimations'),
    ('Lcom/miui/home/recents/GestureStubView;', 'initScreenSizeAndDensity'),
    ('Lcom/miui/home/recents/GestureStubView;', 'getGestureStubWindowParam'),
    ('Lcom/miui/home/launcher/Launcher;', 'animateWallpaperZoom'),
    ('Lcom/miui/home/launcher/wallpaper/WallpaperZoomManager;', 'animateZoomOutTo'),
    ('Lcom/miui/home/launcher/common/BlurUtils;', 'fastBlur'),
    ('Lcom/miui/home/launcher/common/BlurUtils;', 'fastBlurWhenUseCompleteRecentsBlur'),
    ('Lcom/miui/home/launcher/RecentsAndFSGestureUtils;', 'canTaskEnterSmallWindow'),
    ('Lcom/miui/home/recents/views/RecentMenuView;', 'isSupportMultiWindow'),
    ('Lcom/miui/home/launcher/DeviceConfig;', 'supportsMultiWindowAndNotInSecuritySpace'),
    ('Lcom/miui/home/launcher/DeviceConfig;', 'isInSplitSelectState'),
    ('Lcom/miui/launcher/utils/MiuiSettingsUtils;', 'isSystemAnimationOpen'),
    ('Lcom/android/server/wm/ActivityTaskManagerServiceImpl;', 'inResizeBlackList'),
    ('Lcom/android/systemui/statusbar/BlurUtils;', 'applyBlur'),
    ('Lcom/android/systemui/statusbar/policy/BlurUtilsExt;', 'applyBlurByRadius'),
    ('Lcom/android/systemui/statusbar/policy/BlurUtilsExt;', 'applyBlur'),
    ('Lcom/android/systemui/controlcenter/phone/ControlPanelWindowManager;', 'applyBlurRatio')
)
ORDER BY m.method_descriptor;

SELECT DISTINCT d.entry_name, c.method, c.callee
FROM method_calls c JOIN dex_files d USING (file_id)
WHERE (c.method IN (
    'Lcom/android/systemui/statusbar/NotificationShadeDepthController$updateBlurCallback$1;->doFrame(J)V',
    'Lcom/android/systemui/controlcenter/phone/ControlPanelWindowManager;->setBlurRatio(FZ)V'
) AND c.callee LIKE '%->applyBlur%')
OR c.callee IN (
    'Lcom/miui/home/recents/GestureStubView;->initScreenSizeAndDensity()V',
    'Lcom/miui/home/recents/GestureStubView;->setSize(I)V',
    'Lcom/miui/home/recents/util/RectFSpringAnim;->initAllAnimations()V',
    'Lcom/miui/home/launcher/Launcher;->animateWallpaperZoom(Z)V',
    'Lcom/miui/home/launcher/wallpaper/WallpaperZoomManager;->animateZoomOutTo(FZ)V',
    'Lcom/miui/home/launcher/common/BlurUtils;->fastBlur(FLandroid/view/Window;Z)Landroid/animation/ValueAnimator;',
    'Lcom/miui/home/launcher/RecentsAndFSGestureUtils;->canTaskEnterSmallWindow(Landroid/content/Context;Lcom/android/systemui/shared/recents/model/Task;Ljava/lang/String;II)Z',
    'Lcom/miui/home/launcher/RecentsAndFSGestureUtils;->canTaskEnterSmallWindow(Landroid/content/Context;Ljava/lang/String;II)Z'
)
ORDER BY c.method, c.callee;

-- Identify timeout candidates by the same integer feeding preview and touch scheduling.
-- Confirm the data flow, accessibility branch and guide delay with decode.
SELECT d.entry_name, f.field, COUNT(DISTINCT f.method) AS callers
FROM method_field_accesses f JOIN dex_files d USING (file_id)
JOIN method_calls c ON c.file_id = f.file_id AND c.method_idx = f.method_idx
WHERE c.callee = 'Landroid/os/Handler;->postDelayed(Ljava/lang/Runnable;J)Z'
  AND f.field GLOB 'Lcom/miui/screenshot/*:I'
  AND (f.method LIKE '%(Ljava/lang/Runnable;)V' OR f.method LIKE '%(Landroid/view/MotionEvent;)Z')
GROUP BY d.entry_name, f.field
HAVING COUNT(DISTINCT f.method) >= 2
ORDER BY f.field;

-- A static preview timeout can carry the accessibility delay into the next instance.
SELECT DISTINCT d.entry_name, f.method, a.kind, f.field, f.using_type
FROM method_field_accesses f JOIN dex_files d USING (file_id)
JOIN class_fields a ON a.file_id = f.file_id AND a.field_idx = f.field_idx
JOIN method_calls c ON c.file_id = f.file_id AND c.method_idx = f.method_idx
WHERE f.method_name = '<init>'
  AND f.field IN ('Lcom/miui/screenshot/h0;->G0:I', 'Lcom/miui/screenshot/i;->R:I')
  AND c.callee = 'Landroid/view/accessibility/AccessibilityManager;->isEnabled()Z'
ORDER BY f.method, f.using_type;
