-- Check the saver definition, then decode the returned method to verify
-- that the same bitmap is compressed synchronously with quality 100.
SELECT DISTINCT m.file_id, m.method_idx, m.descriptor
FROM method_strings s
JOIN methods m ON m.file_id = s.file_id AND m.method_idx = s.method_idx
WHERE s.value LIKE '%saveBitmapToUri: external storage%'
  AND m.descriptor LIKE '%(Landroid/content/Context;Landroid/graphics/Bitmap;Landroid/net/Uri;Ljava/io/OutputStream;Landroid/graphics/Bitmap$CompressFormat;%Z)Z'
  AND m.param_count IN (7, 8)
ORDER BY m.file_id, m.method_idx;
