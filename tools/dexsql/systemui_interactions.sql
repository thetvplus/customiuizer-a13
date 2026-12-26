-- SystemUI: A13 native tile creation includes initialization and stale scheduling.
SELECT d.entry_name, m.method_descriptor, m.access_flags
FROM class_methods m JOIN dex_files d USING (file_id)
WHERE (m.class_descriptor='Lcom/android/systemui/qs/tileimpl/MiuiQSFactory;'
       AND m.method_name IN ('createTile','createTileInternal'))
   OR (m.class_descriptor='Lcom/android/systemui/qs/tileimpl/QSTileImpl;'
       AND m.method_name IN ('click','refreshState','handleDestroy'))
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
   OR (method_class='Lcom/android/systemui/qs/tileimpl/QSTileImpl;' AND method_name='handleDestroy'
       AND callee_name='handleSetListening')
ORDER BY method, callee;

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
