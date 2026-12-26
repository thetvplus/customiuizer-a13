-- Include framework.jar for the Application declarations. Missing input is unknown.
SELECT d.source_path, d.entry_name, m.method_descriptor
FROM class_methods m JOIN dex_files d USING (file_id)
WHERE m.method_descriptor IN (
 'Landroid/app/Application;->attach(Landroid/content/Context;)V',
 'Landroid/app/Application;->onCreate()V',
 'Lcom/android/systemui/SystemUIApplication;->onCreate()V',
 'Lcom/android/systemui/statusbar/phone/CentralSurfacesImpl;->start()V')
ORDER BY d.file_id, m.method_idx;

-- GlobalActions binds its receiver to the context read by the actual start method.
SELECT DISTINCT d.source_path, d.entry_name, a.method, a.field
FROM method_field_accesses a JOIN dex_files d USING (file_id)
WHERE a.method = 'Lcom/android/systemui/statusbar/phone/CentralSurfacesImpl;->start()V'
  AND a.field_name = 'mContext' AND a.field_type = 'Landroid/content/Context;';
