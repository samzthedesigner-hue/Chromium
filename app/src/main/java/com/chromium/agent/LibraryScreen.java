package com.chromium.agent;
import android.app.*;
import android.content.*;
import android.speech.tts.TextToSpeech;
import java.util.Locale;
import android.graphics.Color;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.drawable.GradientDrawable;
import android.os.*;
import android.view.*;
import android.view.inputmethod.InputMethodManager;
import android.widget.*;
import org.json.*;
import java.io.*;
import java.util.concurrent.CountDownLatch;
abstract class LibraryScreen extends ChatScreen {
    void showLibrary() {
        File[] fs = library.list();
        String[] n = new String[fs.length+1];
        n[0] = "\u2315 Search Library";
        for (int i = 0; i<fs.length; i++)n[i+1] = fs[i].getName();
        new AlertDialog.Builder(this).setTitle("Library \u00b7 "+fs.length+" files").setItems(n, (d,
                i) -> {
            if (i == 0)searchLibrary();
            else preview(fs[i-1]);
        }).setNeutralButton("Folders", (d, w) -> showLibraryFolders()).setPositiveButton("Import", (
                d, w) -> pickFile()).setNegativeButton("Close", null).show();
    }
    void refreshAttachmentTray() {
        if (attachmentTray == null)return;
        attachmentTray.removeAllViews();
        for (String name:new java.util.ArrayList<>(pendingAttachments)) {
            LinearLayout chip = new LinearLayout(this);
            chip.setOrientation(LinearLayout.HORIZONTAL);
            chip.setGravity(Gravity.CENTER_VERTICAL);
            chip.setBackgroundColor(0xff252b38);
            Button open = button("\ud83d\udcce "+name, () -> {
                try {
                    previewAttachment(store.safe(store.library, name));
                } catch (Exception e) {
                    status.setText(e.getMessage());
                }
            });
            chip.addView(open);
            Button remove = button("\u00d7", () -> {
                pendingAttachments.remove(name);
                refreshAttachmentTray();
            });
            chip.addView(remove);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
            lp.setMargins(4, 2, 4, 2);
            attachmentTray.addView(chip, lp);
        }
        if (importProgress != null)importProgress.setVisibility(importingCount>0 ?
                View.VISIBLE:View.GONE);
    }
    void previewAttachment(File file) {
        try {
            String n = file.getName().toLowerCase();
            if (n.endsWith(".png") || n.endsWith(".jpg") || n.endsWith(".jpeg") || n.endsWith(
                    ".webp")) {
                BitmapFactory.Options bounds = new BitmapFactory.Options();
                bounds.inJustDecodeBounds = true;
                BitmapFactory.decodeFile(file.getAbsolutePath(), bounds);
                BitmapFactory.Options o = new BitmapFactory.Options();
                int sample = 1;
                while (Math.max(bounds.outWidth/sample, bounds.outHeight/sample)>1400)sample *= 2;
                o.inSampleSize = sample;
                android.graphics.Bitmap bm = BitmapFactory.decodeFile(file.getAbsolutePath(), o);
                if (bm == null)throw new IOException("Could not preview image");
                ImageView image = new ImageView(this);
                image.setImageBitmap(bm);
                image.setAdjustViewBounds(true);
                ScrollView sc = new ScrollView(this);
                sc.addView(image);
                new AlertDialog.Builder(this).setTitle(file.getName()).setView(sc).setPositiveButton
                        ("Close", (d, w) -> bm.recycle()).show();
                return;
            }
            if (n.endsWith(".mp4") || n.endsWith(".mkv") || n.endsWith(".mov") || n.endsWith(".webm")
                    || n.endsWith(".3gp") || n.endsWith(".3gpp") || n.endsWith(".m4v") || n.endsWith
                    (".avi")) {
                VideoView video = new VideoView(this);
                video.setVideoPath(file.getAbsolutePath());
                android.widget.MediaController controls = new android.widget.MediaController(this);
                controls.setAnchorView(video);
                video.setMediaController(controls);
                AlertDialog videoDialog = new AlertDialog.Builder(this).setTitle(file.getName())
                        .setView(video).setPositiveButton("Close", null).create();
                videoDialog.setOnDismissListener(d -> video.stopPlayback());
                videoDialog.show();
                video.setOnPreparedListener(mp -> video.start());
                return;
            }
            if (n.endsWith(".mp3") || n.endsWith(".m4a") || n.endsWith(".aac") || n.endsWith(".wav")
                    || n.endsWith(".ogg") || n.endsWith(".flac") || n.endsWith(".amr") || n.endsWith
                    (".oga") || n.endsWith(".opus") || n.endsWith(".aiff") || n.endsWith(".aif") ||
                    n.endsWith(".caf") || n.endsWith(".m4b")) {
                LinearLayout box = new LinearLayout(this);
                box.setOrientation(LinearLayout.VERTICAL);
                TextView info = new TextView(this);
                info.setText("Preparing audio\u2026");
                box.addView(info);
                final android.media.MediaPlayer player = new android.media.MediaPlayer();
                final Button[] playRef = new Button[1];
                playRef[0] = button("Play", () -> {
                    if (player.isPlaying()) {
                        player.pause();
                        playRef[0].setText("Resume");
                    } else {
                        player.start();
                        playRef[0].setText("Pause");
                    }
                });
                playRef[0].setEnabled(false);
                box.addView(playRef[0]);
                player.setDataSource(file.getAbsolutePath());
                player.setOnPreparedListener(mp -> {
                    info.setText("Duration: "+(mp.getDuration()/1000)+" seconds");
                    playRef[0].setEnabled(true);
                });
                player.setOnCompletionListener(mp -> playRef[0].setText("Play again"));
                player.prepareAsync();
                AlertDialog dialog = new AlertDialog.Builder(this).setTitle(file.getName()).setView(
                        box).setPositiveButton("Close", null).create();
                dialog.setOnDismissListener(d -> player.release());
                dialog.show();
                return;
            }
            if (n.endsWith(".pdf")) {
                android.os.ParcelFileDescriptor fd = android.os.ParcelFileDescriptor.open(file,
                        android.os.ParcelFileDescriptor.MODE_READ_ONLY);
                android.graphics.pdf.PdfRenderer renderer = new android.graphics.pdf.PdfRenderer(fd);
                if (renderer.getPageCount()>0) {
                    android.graphics.pdf.PdfRenderer.Page page = renderer.openPage(0);
                    float scale = Math.min(2f, 1800f/Math.max(page.getWidth(), page.getHeight()));
                    Bitmap bm = Bitmap.createBitmap(Math.max(1, (int)(page.getWidth()*scale)),
                            Math.max(1, (int)(page.getHeight()*scale)), Bitmap.Config.ARGB_8888);
                    page.render(bm, null, null,
                            android.graphics.pdf.PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY);
                    page.close();
                    ImageView image = new ImageView(this);
                    image.setImageBitmap(bm);
                    image.setAdjustViewBounds(true);
                    new AlertDialog.Builder(this).setTitle(file.getName()+" \u00b7 page 1").setView(
                            image).setPositiveButton("Close", (d, w) -> bm.recycle()).show();
                }
                renderer.close();
                fd.close();
                return;
            }
            preview(file);
        } catch (Exception e) {
            status.setText("Preview unavailable: "+e.getMessage());
        }
    }
    void searchLibrary() {
        EditText query = new EditText(this);
        query.setHint("Search filenames and extracted document text");
        new AlertDialog.Builder(this).setTitle("Search Library").setView(query).setPositiveButton(
                "Search", (d, w) -> {
            String q = query.getText().toString().trim();
            new Thread(() -> {
                try {
                    String raw = library.searchText(q, 16000);
                    String[] lines = raw.split("\\n");
                    java.util.ArrayList<String> names = new java.util.ArrayList<>(), rows = new
                            java.util.ArrayList<>();
                    for (String line:lines) {
                        int at = line.indexOf(": ");
                        if (at <= 0)continue;
                        String name = line.substring(0, at);
                        names.add(name);
                        rows.add(line);
                    }
                    runOnUiThread(() -> {
                        if (rows.isEmpty()) {
                            new AlertDialog.Builder(this).setTitle("Library search").setMessage(raw)
                                    .setPositiveButton("Close", null).show();
                            return;
                        }
                        new AlertDialog.Builder(this).setTitle("Library results").setItems(
                                rows.toArray(new String[0]), (x, index) -> {
                            try {
                                preview(store.safe(store.library, names.get(index)));
                            } catch (Exception openError) {
                                status.setText("Could not open Library result: "+
                                        openError.getMessage());
                            }
                        }).setPositiveButton("Close", null).show();
                    });
                } catch (Exception e) {
                    runOnUiThread(() -> status.setText("Library search failed: "+e.getMessage()));
                }
            }, "Chromium-Library-Search").start();
        }).setNegativeButton("Cancel", null).show();
    }
    void showLibraryFolders() {
        try {
            JSONArray folders = library.folders();
            String[] names = new String[folders.length()+1];
            names[0] = "(Root)";
            for (int i = 0; i<folders.length(); i++)names[i+1] = folders.getString(i);
            new AlertDialog.Builder(this).setTitle("Library folders").setItems(names, (d, i) ->
                    showFolderContents(i == 0 ? "":names[i])).setPositiveButton("Create folder", (d,
                    w) -> {
                EditText input = new EditText(this);
                input.setHint("Folder path (e.g. Work/Research)");
                new AlertDialog.Builder(this).setTitle("Create Library folder").setView(input)
                        .setPositiveButton("Create", (x, y) -> {
                    try {
                        if (library.createFolder(input.getText().toString()))status.setText(
                                "Folder created.");
                        else status.setText("Folder already exists.");
                        showLibraryFolders();
                    } catch (Exception e) {
                        status.setText(e.getMessage());
                    }
                }).setNegativeButton("Cancel", null).show();
            }).setNegativeButton("Close", null).show();
        } catch (Exception e) {
            status.setText(e.getMessage());
        }
    }
    void showFolderContents(String folder) {
        try {
            File[] fs = library.listInFolder(folder);
            String[] names = new String[fs.length];
            for (int i = 0; i<fs.length; i++)names[i] = fs[i].getName();
            new AlertDialog.Builder(this).setTitle("Library \u00b7 "+(folder.isEmpty() ? "Root"
                    :folder)).setItems(names, (d, i) -> preview(fs[i])).setPositiveButton("Close",
                    null).setNeutralButton("Folders", (d, w) -> showLibraryFolders()).show();
        } catch (Exception e) {
            status.setText(e.getMessage());
        }
    }
    void moveLibraryFile(File file) {
        try {
            JSONArray folders = library.folders();
            String[] choices = new String[folders.length()+1];
            choices[0] = "(Root)";
            for (int i = 0; i<folders.length(); i++)choices[i+1] = folders.getString(i);
            new AlertDialog.Builder(this).setTitle("Move "+file.getName()).setItems(choices, (d, i)
                    -> {
                try {
                    library.moveToFolder(file.getName(), i == 0 ? "":choices[i]);
                    status.setText("Moved to "+choices[i]);
                    showLibrary();
                } catch (Exception e) {
                    status.setText(e.getMessage());
                }
            }).setNegativeButton("Cancel", null).show();
        } catch (Exception e) {
            status.setText(e.getMessage());
        }
    }
    void preview(File f) {
        try {
            String body = f.length()<4000000 ? library.readText(f.getName()):
                    "File stored in Library ("+f.length()+" bytes).";
            new AlertDialog.Builder(this).setTitle(f.getName()).setMessage(body).setItems(new
                    String[] {
                "Preview", "Rename", "Delete", "Move to folder", "Run OCR"
            }, (d, choice) -> {
                if (choice == 0) {
                    previewAttachment(f);
                } else if (choice == 1) {
                    EditText name = new EditText(this);
                    name.setText(f.getName());
                    new AlertDialog.Builder(this).setTitle("Rename Library item").setView(name)
                            .setPositiveButton("Save", (x, w) -> {
                        try {
                            if (library.rename(f.getName(), name.getText().toString().trim())) {
                                status.setText("Renamed");
                                showLibrary();
                            } else status.setText("Rename failed");
                        } catch (Exception e) {
                            status.setText(e.getMessage());
                        }
                    }).setNegativeButton("Cancel", null).show();
                } else if (choice == 2) {
                    new AlertDialog.Builder(this).setMessage("Delete "+f.getName()+"?")
                            .setPositiveButton("Delete", (x, w) -> {
                        try {
                            library.delete(f.getName());
                            showLibrary();
                        } catch (Exception e) {
                            status.setText(e.getMessage());
                        }
                    }).setNegativeButton("Cancel", null).show();
                } else if (choice == 3) {
                    moveLibraryFile(f);
                } else new Thread(() -> {
                    try {
                        String text = OcrProcessor.extract(this, f);
                        runOnUiThread(() -> new AlertDialog.Builder(this).setTitle("Extracted text")
                                .setMessage(text).setPositiveButton("Close", null).show());
                    } catch (Exception e) {
                        runOnUiThread(() -> status.setText("OCR failed: "+e.getMessage()));
                    }
                }).start();
            }).setPositiveButton("Close", null).show();
        } catch (Exception e) {
            status.setText(e.getMessage());
        }
    }
    void attachmentMenu() {
        new AlertDialog.Builder(this).setTitle("Add to Library / conversation").setItems(new
                String[] {
            "Browse photos, files, audio or video", "Take full-resolution photo / document page",
                    "Scan multi-page document to PDF"
        }, (d, w) -> {
            if (w == 0)pickFile();
            else if (w == 1)startCamera();
            else scanDocument();
        }).show();
    }
    void scanDocument() {
        try {
            com.google.mlkit.vision.documentscanner.GmsDocumentScannerOptions options = new
                    com.google.mlkit.vision.documentscanner.GmsDocumentScannerOptions.Builder()
                    .setGalleryImportAllowed(true).setPageLimit(30).setResultFormats(
                    com.google.mlkit.vision.documentscanner.GmsDocumentScannerOptions.RESULT_FORMAT_JPEG,
                    com.google.mlkit.vision.documentscanner.GmsDocumentScannerOptions.RESULT_FORMAT_PDF)
                    .setScannerMode(
                    com.google.mlkit.vision.documentscanner.GmsDocumentScannerOptions.SCANNER_MODE_FULL)
                    .build();
            com.google.mlkit.vision.documentscanner.GmsDocumentScanning.getClient(options)
                    .getStartScanIntent(this).addOnSuccessListener(sender -> {
                try {
                    startIntentSenderForResult(sender, 24, null, 0, 0, 0);
                } catch (Exception e) {
                    status.setText("Could not open document scanner: "+e.getMessage());
                }
            }).addOnFailureListener(e -> status.setText("Document scanner unavailable: "+
                    e.getMessage()));
        } catch (Exception e) {
            status.setText("Document scanner unavailable: "+e.getMessage());
        }
    }
    void startCamera() {
        try {
            File dir = new File(getCacheDir(), "camera");
            if (!dir.exists() && !dir.mkdirs())throw new IOException(
                    "Could not create camera folder");
            pendingCameraFile = File.createTempFile("capture-", ".jpg", dir);
            android.net.Uri uri = androidx.core.content.FileProvider.getUriForFile(this,
                    getPackageName()+".fileprovider", pendingCameraFile);
            Intent i = new Intent("android.media.action.IMAGE_CAPTURE");
            i.putExtra(android.provider.MediaStore.EXTRA_OUTPUT, uri);
            i.setClipData(android.content.ClipData.newUri(getContentResolver(), "Camera capture",
                    uri));
            i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION|Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
            startActivityForResult(i, 23);
        } catch (Exception e) {
            if (pendingCameraFile != null)pendingCameraFile.delete();
            pendingCameraFile = null;
            status.setText("Camera unavailable: "+e.getMessage());
        }
    }
    void pickFile() {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        i.setType("*/*");
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
        startActivityForResult(i, 21);
    }
    @Override protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (req == 24) {
            if (res == RESULT_OK && data != null) {
                try {
                    com.google.mlkit.vision.documentscanner.GmsDocumentScanningResult scan =
                            com.google.mlkit.vision.documentscanner.GmsDocumentScanningResult.fromActivityResultIntent
                            (data);
                    if (scan != null) {
                        java.util.List<
                                com.google.mlkit.vision.documentscanner.GmsDocumentScanningResult.Page
                                > pages = scan.getPages();
                        if (pages != null)for (
                                com.google.mlkit.vision.documentscanner.GmsDocumentScanningResult.Page
                                page:pages)importUri(page.getImageUri());
                        com.google.mlkit.vision.documentscanner.GmsDocumentScanningResult.Pdf pdf =
                                scan.getPdf();
                        if (pdf != null)importUri(pdf.getUri());
                        status.setText("Scanned pages imported to Chromium Library.");
                    }
                } catch (Exception e) {
                    status.setText("Could not import scanned document: "+e.getMessage());
                }
            }
            return;
        }
        if (req == 23) {
            try {
                if (res == RESULT_OK && pendingCameraFile != null && pendingCameraFile.exists() &&
                        pendingCameraFile.length()>0) {
                    String name = "camera-"+System.currentTimeMillis()+".jpg";
                    try(InputStream photo = new FileInputStream(pendingCameraFile)) {
                        library.importFile(name, photo, "image/jpeg");
                    }
                    pendingAttachments.add(name);
                    refreshAttachmentTray();
                    status.setText(("Full-resolution photo attached. OCR and image analysis will " +
                            "run when sent."));
                } else if (res == RESULT_OK && data != null && data.getExtras() != null) {
                    android.graphics.Bitmap bm = (android.graphics.Bitmap)data.getExtras().get(
                            "data");
                    if (bm != null) {
                        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
                        bm.compress(android.graphics.Bitmap.CompressFormat.JPEG, 90, bytes);
                        String name = "camera-preview-"+System.currentTimeMillis()+".jpg";
                        library.importFile(name, new ByteArrayInputStream(bytes.toByteArray()),
                                "image/jpeg");
                        pendingAttachments.add(name);
                        refreshAttachmentTray();
                        status.setText("Camera preview attached.");
                    }
                }
            } catch (Exception e) {
                status.setText("Camera import failed: "+e.getMessage());
            } finally {
                if (pendingCameraFile != null)pendingCameraFile.delete();
                pendingCameraFile = null;
            }
            return;
        }
        if (req == 22 && res == RESULT_OK && data != null) {
            java.util.ArrayList<String> a = data.getStringArrayListExtra(
                    "android.speech.extra.RESULTS");
            if (a != null && !a.isEmpty())input.setText(a.get(0));
            return;
        }
        if (req == 21 && res == RESULT_OK && data != null)try {
            if (data.getClipData() != null) {
                for (int x = 0; x<data.getClipData().getItemCount(); x++)importUri(data.getClipData()
                        .getItemAt(x).getUri());
            } else if (data.getData() != null)importUri(data.getData());
            status.setText("Importing selected items\u2026");
        } catch (Exception e) {
            status.setText("Import failed: "+e.getMessage());
        }
    }
    void importUri(android.net.Uri u) {
        String name = "file-"+System.currentTimeMillis();
        android.database.Cursor cursor = getContentResolver().query(u, null, null, null, null);
        if (cursor != null) {
            try {
                int ix = cursor.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME);
                if (ix >= 0 && cursor.moveToFirst())name = cursor.getString(ix);
            } catch (Exception ignored) {
            } finally {
                cursor.close();
            }
        }
        try {
            File existing = store.safe(store.library, name);
            if (existing.exists()) {
                int dot = name.lastIndexOf('.');
                name = (dot>0 ? name.substring(0, dot):name)+"-"+System.currentTimeMillis()+(dot>0 ?
                        name.substring(dot):"");
            }
        } catch (Exception ignored) {
        }
        final String finalName = name;
        final String mime = getContentResolver().getType(u);
        importingCount++;
        refreshAttachmentTray();
        status.setText("Importing "+finalName+"\u2026");
        new Thread(() -> {
            try {
                InputStream in = getContentResolver().openInputStream(u);
                if (in == null)throw new IOException("Could not open selected file");
                library.importFile(finalName, in, mime);
                runOnUiThread(() -> {
                    pendingAttachments.add(finalName);
                    importingCount = Math.max(0, importingCount-1);
                    refreshAttachmentTray();
                    status.setText("Attached "+finalName);
                });
            } catch (Exception e) {
                runOnUiThread(() -> {
                    importingCount = Math.max(0, importingCount-1);
                    refreshAttachmentTray();
                    status.setText("Import failed: "+e.getMessage());
                });
            }
        }, "Chromium-Library-Import").start();
    }
}
