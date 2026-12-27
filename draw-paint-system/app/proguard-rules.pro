# Nama enum tersimpan di JSON buku/karya dan pengaturan (valueOf/name), jadi tidak boleh diganti R8.
-keepclassmembers enum com.drawpaint.app.** {
    <fields>;
    public static **[] values();
    public static ** valueOf(java.lang.String);
}

# Laporan crash tetap menunjukkan nomor baris (pakai mapping.txt untuk nama asli).
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile

# OkHttp: kelas platform opsional yang tidak ada di Android.
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**

# Credential Manager memuat penghubung ke Google Play services lewat nama kelasnya.
-if class androidx.credentials.CredentialManager
-keep class androidx.credentials.playservices.** { *; }

# PDFBox: penangan sandi dibuat lewat refleksi; pembaca JPEG 2000 opsional.
-keep class com.tom_roush.pdfbox.pdmodel.encryption.** { *; }
-dontwarn com.gemalto.jp2.**

# Room (dipakai WorkManager) membuat *_Impl lewat refleksi. Aturan bawaannya hanya mempertahankan nama kelas; mode penuh
# R8 tetap membuang konstruktornya, dan aplikasi crash saat dibuka (NoSuchMethodException: WorkDatabase_Impl.<init>).
-keep class * extends androidx.room.RoomDatabase { <init>(); }
# Hal yang sama untuk kelas yang dibuat lewat nama dari manifest atau metadata.
-keep class * implements androidx.startup.Initializer { <init>(); }
-keep class * implements com.google.firebase.components.ComponentRegistrar { <init>(); }
-keep class * extends androidx.work.ListenableWorker { <init>(android.content.Context, androidx.work.WorkerParameters); }
