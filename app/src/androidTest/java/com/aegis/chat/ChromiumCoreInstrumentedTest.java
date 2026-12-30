package com.aegis.chat;

import android.content.Context;
import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import com.tom_roush.pdfbox.pdmodel.PDDocument;
import com.tom_roush.pdfbox.pdmodel.PDPage;
import java.io.ByteArrayInputStream;
import java.io.File;
import static org.junit.Assert.*;
import org.junit.Test;
import org.junit.runner.RunWith;

@RunWith(AndroidJUnit4.class)
public class ChromiumCoreInstrumentedTest {
  @Test public void vaultRoundTripsEncryptedCredential() throws Exception {
    Context context=ApplicationProvider.getApplicationContext();
    VaultStore vault=new VaultStore(context);
    String key="chromium_instrumented_smoke";
    try {
      vault.put(key,"temporary-test-secret");
      assertEquals("temporary-test-secret",vault.get(key));
    } finally {
      vault.delete(key);
    }
  }

  @Test public void libraryStoresFilesAndNestedFolderMetadata() throws Exception {
    Context context=ApplicationProvider.getApplicationContext();
    LibraryStore library=new LibraryStore(new Store(context));
    String suffix=String.valueOf(System.currentTimeMillis());
    String name="chromium-smoke-"+suffix+".txt";
    String folder="Smoke-"+suffix+"/Nested";
    try {
      library.createFolder(folder);
      library.importFile(name,new ByteArrayInputStream("Chromium library smoke test".getBytes("UTF-8")),"text/plain");
      library.moveToFolder(name,folder);
      assertEquals(1,library.listInFolder(folder).length);
      assertTrue(library.readText(name).contains("Chromium library smoke test"));
    } finally {
      library.delete(name);
    }
  }

  @Test public void scheduledTasksCanBeQueuedAndCancelled() throws Exception {
    Context context=ApplicationProvider.getApplicationContext();
    TaskQueue queue=new TaskQueue(context,new Store(context));
    org.json.JSONObject task=queue.enqueue("Smoke task","Do not execute this smoke test task.",System.currentTimeMillis()+3600000L,"once");
    String id=task.getString("id");
    assertTrue(queue.remove(id));
    org.json.JSONArray remaining=queue.list();
    for(int i=0;i<remaining.length();i++)assertNotEquals(id,remaining.getJSONObject(i).optString("id"));
  }

  @Test public void bundledOfflineVoiceProducesPlayableWav() throws Exception {
    Context context=ApplicationProvider.getApplicationContext();
    OfflineVoice voice=new OfflineVoice(context);
    File wav=null;
    try {
      wav=voice.synthesize("Hello Boss.");
      assertNotNull(wav);
      assertTrue(wav.length()>44);
    } finally {
      if(wav!=null)wav.delete();
      voice.release();
    }
  }

  @Test public void pdfRotationPreservesPageAndWritesNewCopy() throws Exception {
    Context context=ApplicationProvider.getApplicationContext();
    File source=File.createTempFile("chromium-pdf-source-",".pdf",context.getCacheDir());
    File rotated=null;
    try {
      try(PDDocument document=new PDDocument()){
        document.addPage(new PDPage());
        document.save(source);
      }
      rotated=PdfEditor.rotate(context,source,-1,90);
      try(PDDocument document=PDDocument.load(rotated)){
        assertEquals(1,document.getNumberOfPages());
        assertEquals(90,document.getPage(0).getRotation());
      }
    } finally {
      source.delete();
      if(rotated!=null)rotated.delete();
    }
  }
}
