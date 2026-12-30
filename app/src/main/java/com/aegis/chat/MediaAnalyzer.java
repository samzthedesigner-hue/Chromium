package com.aegis.chat;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.media.MediaMetadataRetriever;
import android.media.MediaExtractor;
import android.media.MediaFormat;
import android.media.MediaMuxer;
import com.google.android.gms.tasks.Tasks;
import com.google.mlkit.vision.common.InputImage;
import com.google.mlkit.vision.label.*;
import com.google.mlkit.vision.label.defaults.ImageLabelerOptions;
import java.io.File;
import java.nio.ByteBuffer;

/** Local image/video analysis and Android-native audio transcription. */
public final class MediaAnalyzer {
  private MediaAnalyzer() {}

  public static String analyze(Context c, File f) throws Exception {\n    Store store=new Store(c);File cached=store.safe(store.indexes,f.getName()+".analysis.txt");if(cached.exists())return Store.read(cached);String result=analyzeUncached(c,f);Store.write(cached,result,false);return result;\n  }\n\n  private static String analyzeUncached(Context c, File f) throws Exception {
    String n=f.getName().toLowerCase();
    if(n.endsWith(".pdf")) return OcrProcessor.extract(c,f);
    if(isAudio(n)) return "Audio transcription (Android on-device):\n"+AudioTranscriber.transcribe(c,f);
    if(isVideo(n)) return video(c,f);
    BitmapFactory.Options o=new BitmapFactory.Options(); o.inSampleSize=2;
    Bitmap b=BitmapFactory.decodeFile(f.getAbsolutePath(),o);
    if(b==null) throw new Exception("Unsupported media file");
    try { return "Image labels: "+labels(b)+"\nVisible text: "+OcrProcessor.extract(c,f); }
    finally { b.recycle(); }
  }

  private static boolean isAudio(String n) {
    return n.endsWith(".mp3")||n.endsWith(".m4a")||n.endsWith(".aac")||n.endsWith(".wav")||
      n.endsWith(".ogg")||n.endsWith(".flac")||n.endsWith(".3gp")||n.endsWith(".amr");
  }
  private static boolean isVideo(String n) {
    return n.endsWith(".mp4")||n.endsWith(".mkv")||n.endsWith(".mov")||n.endsWith(".webm")||n.endsWith(".3gpp");
  }

  private static String labels(Bitmap b)throws Exception {
    ImageLabeler l=ImageLabeling.getClient(ImageLabelerOptions.DEFAULT_OPTIONS);
    try {
      java.util.List<ImageLabel> a=Tasks.await(l.process(InputImage.fromBitmap(b,0)));
      StringBuilder s=new StringBuilder();
      for(ImageLabel x:a){if(s.length()>0)s.append(", ");s.append(x.getText()).append(" (").append(Math.round(x.getConfidence()*100)).append("%)");}
      return s.length()==0?"No confident labels":s.toString();
    } finally { l.close(); }
  }

  private static String video(Context c,File f)throws Exception {
    MediaMetadataRetriever r=new MediaMetadataRetriever();
    StringBuilder out=new StringBuilder();
    try {
      r.setDataSource(f.getAbsolutePath());
      String duration=r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION);
      long ms=0;try{ms=Long.parseLong(duration);}catch(Exception ignored){}
      out.append("Video duration: ").append(ms/1000).append(" seconds. Selected visual frames:\n");
      for(int i=0;i<3;i++){
        long at=ms==0?i*1000000L:Math.min(Math.max(0,ms*1000L-1),ms*1000L*i/3);
        Bitmap b=r.getFrameAtTime(at,MediaMetadataRetriever.OPTION_CLOSEST_SYNC);
        if(b==null)continue;
        try{out.append("Frame ").append(i+1).append(": ").append(labels(b)).append("\n");}
        finally{b.recycle();}
      }
    } finally { r.release(); }
    File audio=null;
    try {
      audio=extractAudio(f);
      if(audio!=null) out.append("\nAudio transcript (Android on-device):\n").append(AudioTranscriber.transcribe(c,audio));
      else out.append("\nNo supported audio track was found.");
    } catch(Exception e) {
      out.append("\nAudio transcription unavailable: ").append(e.getMessage());
    } finally { if(audio!=null)audio.delete(); }
    return out.toString();
  }

  /** Copies the compressed audio track into a temporary M4A container without re-encoding. */
  private static File extractAudio(File source)throws Exception {
    MediaExtractor ex=new MediaExtractor(); MediaMuxer mux=null; File out=File.createTempFile("chromium-audio-",".m4a");
    boolean started=false,keep=false;
    try {
      ex.setDataSource(source.getAbsolutePath()); int track=-1; MediaFormat format=null;
      for(int i=0;i<ex.getTrackCount();i++){
        MediaFormat f=ex.getTrackFormat(i);String mime=f.getString(MediaFormat.KEY_MIME);
        if(mime!=null&&mime.startsWith("audio/")){track=i;format=f;break;}
      }
      if(track<0){out.delete();return null;}
      ex.selectTrack(track);
      mux=new MediaMuxer(out.getAbsolutePath(),MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4);
      int dst=mux.addTrack(format);mux.start();started=true;
      ByteBuffer buffer=ByteBuffer.allocate(1024*1024);android.media.MediaCodec.BufferInfo info=new android.media.MediaCodec.BufferInfo();
      long samples=0;
      while(true){
        buffer.clear();int size=ex.readSampleData(buffer,0);if(size<0)break;
        info.offset=0;info.size=size;info.presentationTimeUs=ex.getSampleTime();info.flags=ex.getSampleFlags();
        mux.writeSampleData(dst,buffer,info);ex.advance();
        samples+=size;if(samples>200L*1024L*1024L)throw new Exception("Embedded audio exceeds 200 MiB.");
      }
      if(samples==0){out.delete();return null;}
      keep=true;return out;
    } finally {
      if(mux!=null){if(started)try{mux.stop();}catch(Exception ignored){}mux.release();}
      ex.release();if(!keep)out.delete();
    }
  }
}
