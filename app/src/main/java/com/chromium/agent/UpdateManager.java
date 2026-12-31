package com.chromium.agent;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.net.Uri;
import android.os.Build;
import android.provider.Settings;
import android.widget.TextView;
import androidx.core.content.FileProvider;
import org.json.JSONArray;
import org.json.JSONObject;
import java.io.*;
import java.net.HttpURLConnection;
import java.net.URL;
import java.security.MessageDigest;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** In-app updater for signed APKs published by the Chromium GitHub Actions release workflow. */
final class UpdateManager {
    private static final String API = "https://api.github.com/repos/samzthedesigner-hue/Chromium/releases?per_page=20";
    private static final String PREFS = "chromium_updates";
    private static final String PENDING = "pending_apk";
    private static final long MAX_APK = 180L * 1024L * 1024L;

    interface Callback { void done(Release release, Exception error); }

    static final class Release {
        final String tag, apkUrl, apkName, checksumUrl, checksumName;
        final long versionCode, size;
        Release(String tag, String apkUrl, String apkName, String checksumUrl,
                String checksumName, long versionCode, long size) {
            this.tag=tag; this.apkUrl=apkUrl; this.apkName=apkName;
            this.checksumUrl=checksumUrl; this.checksumName=checksumName;
            this.versionCode=versionCode; this.size=size;
        }
    }

    private UpdateManager() {}

    static void check(Activity activity, Callback callback) {
        new Thread(() -> {
            Release release = null;
            Exception failure = null;
            try { release = latest(); }
            catch (Exception e) { failure=e; }
            final Release result=release;
            final Exception error=failure;
            activity.runOnUiThread(() -> callback.done(result,error));
        }, "Chromium-Release-Check").start();
    }

    static Release latest() throws Exception {
        JSONArray releases = requestArray(API);
        for (int r=0;r<releases.length();r++) {
            JSONObject json=releases.optJSONObject(r);
            if(json==null)continue;
            String tag=json.optString("tag_name","");
            long code=releaseVersionCode(tag);
            if(tag.isEmpty() || code<=0)continue;
            JSONArray assets=json.optJSONArray("assets");
            if(assets==null)continue;
            String apkUrl=null,apkName=null,checksumUrl=null,checksumName=null;
            long size=0;
            for(int i=0;i<assets.length();i++) {
                JSONObject a=assets.optJSONObject(i);
                if(a==null)continue;
                String name=a.optString("name","");
                String url=a.optString("browser_download_url","");
                if(name.toLowerCase(Locale.US).endsWith(".apk") && !url.isEmpty()) {
                    apkUrl=url; apkName=name; size=a.optLong("size",0);
                } else if("SHA256SUMS.txt".equalsIgnoreCase(name) && !url.isEmpty()) {
                    checksumUrl=url; checksumName=name;
                }
            }
            if(apkUrl!=null && checksumUrl!=null) {
                if(size>MAX_APK)throw new IOException("Release APK exceeds Chromium's 180 MiB safety limit.");
                return new Release(tag,apkUrl,apkName,checksumUrl,checksumName,code,size);
            }
        }
        throw new IOException("No compatible Chromium release with an APK and SHA256SUMS.txt was found.");
    }

    private static JSONArray requestArray(String address) throws Exception {
        HttpURLConnection c=(HttpURLConnection)new URL(address).openConnection();
        c.setConnectTimeout(15000); c.setReadTimeout(20000);
        c.setRequestProperty("Accept","application/vnd.github+json");
        c.setRequestProperty("User-Agent","Chromium-Android-Updater");
        try {
            int status=c.getResponseCode();
            InputStream in=status>=200 && status<300 ? c.getInputStream():c.getErrorStream();
            String body=read(in,2*1024*1024);
            if(status<200 || status>=300)throw new IOException("GitHub release check returned HTTP "+status+": "+body);
            return new JSONArray(body);
        } finally { c.disconnect(); }
    }

    private static long releaseVersionCode(String tag) {
        Matcher m=Pattern.compile("build[.-](\\d+)",Pattern.CASE_INSENSITIVE).matcher(tag);
        if (!m.find()) return -1;
        try { return Long.parseLong(m.group(1))+100L; }
        catch (NumberFormatException e) { return -1; }
    }

    private static JSONObject requestJson(String address) throws Exception {
        HttpURLConnection c=(HttpURLConnection)new URL(address).openConnection();
        c.setConnectTimeout(15000); c.setReadTimeout(20000);
        c.setRequestProperty("Accept","application/vnd.github+json");
        c.setRequestProperty("User-Agent","Chromium-Android-Updater");
        try {
            int status=c.getResponseCode();
            InputStream in=status>=200 && status<300 ? c.getInputStream():c.getErrorStream();
            String body=read(in,1024*1024);
            if (status<200 || status>=300) throw new IOException("GitHub release check returned HTTP "+status+": "+body);
            return new JSONObject(body);
        } finally { c.disconnect(); }
    }

    private static String read(InputStream in,int max) throws Exception {
        if(in==null)return "";
        try(InputStream input=in; ByteArrayOutputStream out=new ByteArrayOutputStream()) {
            byte[] b=new byte[8192]; int n;
            while((n=input.read(b))!=-1) {
                if(out.size()+n>max) throw new IOException("Response exceeded size limit.");
                out.write(b,0,n);
            }
            return out.toString("UTF-8");
        }
    }

    static void show(Activity activity) {
        TextView message=new TextView(activity);
        message.setPadding(42,24,42,12);
        message.setText("Checking GitHub Releases…");
        final Release[] available=new Release[1];
        AlertDialog dialog=new AlertDialog.Builder(activity).setTitle("Chromium updates")
                .setView(message)
                .setPositiveButton("Download & install",(d,w)->{
                    if(available[0]!=null)downloadAndInstall(activity,available[0]);
                }).setNegativeButton("Close",null).create();
        dialog.setOnShowListener(d->dialog.getButton(AlertDialog.BUTTON_POSITIVE).setEnabled(false));
        dialog.show();
        check(activity,(release,error)->{
            if(activity.isFinishing())return;
            if(error!=null) {
                message.setText("Could not check GitHub Releases.\\n"+error.getMessage());
                return;
            }
            long installed=installedVersionCode(activity);
            if(release.versionCode<=installed) {
                message.setText("You're up to date.\\nInstalled build: "+installed+"\\nLatest release: "+release.tag);
                return;
            }
            available[0]=release;
            message.setText("Update available: "+release.tag+"\\nAPK: "+release.apkName+
                    "\\nSize: "+(release.size>0 ? String.format(Locale.US,"%.1f MiB",release.size/1048576.0):"unknown")+
                    "\\n\\nDownload, verify its SHA-256 checksum, then open Android's installer.");
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setEnabled(true);
        });
    }

    static void checkAtLaunch(Activity activity) {
        check(activity,(release,error)->{
            if(activity.isFinishing() || error!=null || release==null)return;
            if(release.versionCode>installedVersionCode(activity)) {
                new AlertDialog.Builder(activity).setTitle("Chromium update available")
                        .setMessage("A newer release ("+release.tag+") is available. Download and install it now?")
                        .setPositiveButton("Update",(d,w)->downloadAndInstall(activity,release))
                        .setNegativeButton("Later",null).show();
            }
        });
    }

    private static long installedVersionCode(Activity activity) {
        try {
            PackageInfo p=activity.getPackageManager().getPackageInfo(activity.getPackageName(),0);
            if(Build.VERSION.SDK_INT>=28)return p.getLongVersionCode();
            return p.versionCode;
        } catch(Exception e) { return 0; }
    }

    private static void downloadAndInstall(Activity activity,Release release) {
        TextView progress=new TextView(activity);
        progress.setPadding(42,24,42,12);
        progress.setText("Downloading Chromium APK…");
        AlertDialog dialog=new AlertDialog.Builder(activity).setTitle("Chromium updater")
                .setView(progress).setCancelable(false).create();
        dialog.show();
        new Thread(()->{
            File apk=null;
            Exception failure=null;
            try {
                File dir=new File(activity.getCacheDir(),"updates");
                if(!dir.exists() && !dir.mkdirs())throw new IOException("Cannot create update cache.");
                apk=new File(dir,"chromium-update.apk");
                File sums=new File(dir,"SHA256SUMS.txt");
                download(release.checksumUrl,sums,1024*1024);
                String expected=findChecksum(Store.read(sums),release.apkName);
                if(expected.isEmpty())throw new IOException("Release checksum file does not contain "+release.apkName);
                download(release.apkUrl,apk,MAX_APK);
                String actual=sha256(apk);
                if(!expected.equalsIgnoreCase(actual))throw new IOException("APK SHA-256 verification failed. Installation was stopped.");
                activity.getSharedPreferences(PREFS,Activity.MODE_PRIVATE).edit().putString(PENDING,apk.getAbsolutePath()).apply();
            } catch(Exception e) { failure=e; }
            final File ready=apk; final Exception error=failure;
            activity.runOnUiThread(()->{
                dialog.dismiss();
                if(error!=null) {
                    new AlertDialog.Builder(activity).setTitle("Update failed").setMessage(error.getMessage())
                            .setPositiveButton("Close",null).show();
                } else {
                    new AlertDialog.Builder(activity).setTitle("APK verified")
                            .setMessage("SHA-256 verified. Android will now handle installation.")
                            .setPositiveButton("Continue",(d,w)->resumeInstall(activity))
                            .setNegativeButton("Later",null).show();
                }
            });
        },"Chromium-APK-Update").start();
    }

    private static void download(String address,File target,long max) throws Exception {
        HttpURLConnection c=(HttpURLConnection)new URL(address).openConnection();
        c.setConnectTimeout(20000); c.setReadTimeout(60000);
        c.setInstanceFollowRedirects(true);
        c.setRequestProperty("User-Agent","Chromium-Android-Updater");
        try {
            int code=c.getResponseCode();
            if(code<200 || code>=300)throw new IOException("Download failed with HTTP "+code);
            long declared=c.getContentLengthLong();
            if(declared>max)throw new IOException("Download exceeds size limit.");
            try(InputStream in=c.getInputStream(); FileOutputStream out=new FileOutputStream(target)) {
                byte[] b=new byte[32768]; int n; long total=0;
                while((n=in.read(b))!=-1) {
                    total+=n;
                    if(total>max)throw new IOException("Download exceeded size limit.");
                    out.write(b,0,n);
                }
                out.getFD().sync();
                if(declared>0 && total!=declared)throw new IOException("Download was incomplete.");
            }
        } finally { c.disconnect(); }
    }

    private static String findChecksum(String text,String filename) {
        for(String line:text.split("\\r?\\n")) {
            String trimmed=line.trim();
            if(trimmed.endsWith(filename)) {
                String[] parts=trimmed.split("\\s+");
                if(parts.length>=2 && parts[0].matches("(?i)[0-9a-f]{64}"))return parts[0];
            }
        }
        return "";
    }

    private static String sha256(File file) throws Exception {
        MessageDigest digest=MessageDigest.getInstance("SHA-256");
        try(InputStream in=new FileInputStream(file)) {
            byte[] b=new byte[32768]; int n;
            while((n=in.read(b))!=-1)digest.update(b,0,n);
        }
        StringBuilder out=new StringBuilder();
        for(byte b:digest.digest())out.append(String.format(Locale.US,"%02x",b&0xff));
        return out.toString();
    }

    static void resumeInstall(Activity activity) {
        String path=activity.getSharedPreferences(PREFS,Activity.MODE_PRIVATE).getString(PENDING,"");
        if(path.isEmpty())return;
        File apk=new File(path);
        if(!apk.isFile()) {
            activity.getSharedPreferences(PREFS,Activity.MODE_PRIVATE).edit().remove(PENDING).apply();
            return;
        }
        android.content.SharedPreferences prefs=activity.getSharedPreferences(PREFS,Activity.MODE_PRIVATE);
        if(Build.VERSION.SDK_INT>=26 && !activity.getPackageManager().canRequestPackageInstalls()) {
            if(prefs.getBoolean("permission_prompted",false)) {
                new AlertDialog.Builder(activity).setTitle("Allow Chromium to install updates")
                        .setMessage("Android requires permission for Chromium to hand the downloaded APK to the system installer.")
                        .setPositiveButton("Open settings",(d,w)->{
                    prefs.edit().putBoolean("permission_prompted",false).apply();
                    Intent settings=new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                            Uri.parse("package:"+activity.getPackageName()));
                    activity.startActivity(settings);
                }).setNegativeButton("Later",null).show();
            } else {
                prefs.edit().putBoolean("permission_prompted",true).apply();
                Intent settings=new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                        Uri.parse("package:"+activity.getPackageName()));
                activity.startActivity(settings);
            }
            return;
        }
        prefs.edit().remove("permission_prompted").apply();
        try {
            Uri uri=FileProvider.getUriForFile(activity,activity.getPackageName()+".fileprovider",apk);
            Intent install=new Intent(Intent.ACTION_VIEW);
            install.setDataAndType(uri,"application/vnd.android.package-archive");
            install.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION|Intent.FLAG_ACTIVITY_NEW_TASK);
            activity.startActivity(install);
            activity.getSharedPreferences(PREFS,Activity.MODE_PRIVATE).edit().remove(PENDING).apply();
        } catch(Exception e) {
            new AlertDialog.Builder(activity).setTitle("Cannot open Android installer")
                    .setMessage(e.getMessage()).setPositiveButton("Close",null).show();
        }
    }
}
