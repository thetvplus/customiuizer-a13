-- One saver can have multiple callers. Method indices are local to each DEX.
-- Match the actual encoder, not an overload that only delegates to it.
WITH savers AS (
    SELECT DISTINCT m.file_id, m.method_idx, m.descriptor
    FROM method_strings s
    JOIN methods m ON m.file_id = s.file_id AND m.method_idx = s.method_idx
    JOIN method_calls c ON c.file_id = m.file_id AND c.method_idx = m.method_idx
    WHERE s.value LIKE '%saveBitmapToUri: external storage%'
      AND m.method_kind IS NOT NULL
      AND m.descriptor GLOB '*(Landroid/content/Context;Landroid/graphics/Bitmap;Landroid/net/Uri;Ljava/io/OutputStream;Landroid/graphics/Bitmap$CompressFormat;L*'
      AND ((m.param_count = 7 AND m.descriptor LIKE '%;Z)Z')
        OR (m.param_count = 8 AND m.descriptor LIKE '%;ZZ)Z'))
      AND c.callee = 'Landroid/graphics/Bitmap;->compress(Landroid/graphics/Bitmap$CompressFormat;ILjava/io/OutputStream;)Z'
)
SELECT DISTINCT d.source_path, d.entry_name, s.method_idx, s.descriptor, c.file_id AS caller_file, c.method AS caller
FROM savers s
JOIN dex_files d ON d.file_id = s.file_id
LEFT JOIN method_calls c ON c.callee = s.descriptor
ORDER BY s.descriptor, c.file_id, c.method;

-- Gallery reads the screenshot folder directly and also caches it in its album contract.
SELECT DISTINCT d.entry_name, a.kind, a.field_descriptor, f.using_type, f.method
FROM class_fields a JOIN dex_files d USING (file_id)
LEFT JOIN method_field_accesses f ON f.field = a.field_descriptor
WHERE a.field_descriptor = 'Lcom/miui/gallery/storage/constants/MIUIStorageConstants;->DIRECTORY_SCREENSHOT_PATH:Ljava/lang/String;'
ORDER BY f.using_type, f.method;
