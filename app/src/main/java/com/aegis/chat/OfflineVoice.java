package com.aegis.chat;

import android.content.Context;
import com.github.csukuangfj.piper.phonemize.PiperPhonemizeKt;
import com.github.csukuangfj.piper.phonemize.PiperPhonemizeResult;
import com.k2fsa.sherpa.onnx.GeneratedAudio;
import com.k2fsa.sherpa.onnx.GenerationConfig;
import com.k2fsa.sherpa.onnx.OfflineTts;
import com.k2fsa.sherpa.onnx.OfflineTtsConfig;
import com.k2fsa.sherpa.onnx.OfflineTtsModelConfig;
import com.k2fsa.sherpa.onnx.OfflineTtsVitsModelConfig;
import java.io.File;
import java.io.FileOutputStream;
import java.io.RandomAccessFile;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;

/** Bundled offline British male TTS using sherpa-onnx and the Southern English Male voice. */
public final class OfflineVoice {
  private OfflineTts engine;

  private synchronized OfflineTts engine(Context context) throws Exception {
    if(engine!=null)return engine;
    File dir=new File(context.getFilesDir(),"chromium_voice/southern_english_male");
    if(!dir.exists()&&!dir.mkdirs())throw new Exception("Could not prepare the offline voice directory.");
    File model=new File(dir,"model.onnx"),tokens=new File(dir,"tokens.txt");
    if(!model.exists()||!tokens.exists()){
      copyAsset(context,"tts/southern_english_male/model.onnx",model);
      copyAsset(context,"tts/southern_english_male/tokens.txt",tokens);
    }
    if(!model.isFile()||model.length()<1000000||!tokens.isFile())throw new Exception("Bundled British voice assets are missing or incomplete.");
    int init=PiperPhonemizeKt.piperPhonemizeInitialize(context.getApplicationContext());
    if(init<0)throw new Exception("Could not initialize the offline phonemizer.");
    OfflineTtsVitsModelConfig vits=OfflineTtsVitsModelConfig.builder()
      .setModel(model.getAbsolutePath()).setTokens(tokens.getAbsolutePath()).build();
    OfflineTtsModelConfig modelConfig=OfflineTtsModelConfig.builder()
      .setVits(vits).setNumThreads(2).setDebug(false).setProvider("cpu").build();
    OfflineTtsConfig config=OfflineTtsConfig.builder()
      .setModel(modelConfig).setMaxNumSentences(1).setSilenceScale(0.2f).build();
    engine=new OfflineTts(config);
    return engine;
  }

  /** Generates long replies in sentence-aware batches and streams PCM into one WAV file. */
  public synchronized File synthesize(Context context,String text) throws Exception {
    if(text==null||text.trim().isEmpty())throw new Exception("There is no response text to read.");
    if(text.length()>100000)throw new Exception("Response exceeds the 100,000-character offline speech limit; use Android TTS for this unusually large response.");
    OfflineTts tts=engine(context);
    ArrayList<String> chunks=split(text,5000);
    File output=File.createTempFile("chromium-voice-",".wav",context.getCacheDir());
    long dataBytes=0;int sampleRate=-1;
    try(RandomAccessFile wav=new RandomAccessFile(output,"rw")){
      wav.setLength(0);wav.write(new byte[44]);
      for(String chunk:chunks){
        PiperPhonemizeResult phonemes=PiperPhonemizeKt.piperPhonemizeText(chunk,tts.getLang()==null||tts.getLang().isEmpty()?"en-gb":tts.getLang());
        if(phonemes==null)throw new Exception("Could not phonemize a response segment.");
        int[][] codes;
        try{
          ArrayList<int[]> nonEmpty=new ArrayList<>();
          for(int i=0;i<phonemes.getNumSentences();i++){int[] row=phonemes.getPhonemes(i);if(row!=null&&row.length>0)nonEmpty.add(row);}
          if(nonEmpty.isEmpty())continue;
          codes=nonEmpty.toArray(new int[0][]);
        }finally{phonemes.close();}
        GenerationConfig generation=new GenerationConfig();
        generation.setSid(0);
        generation.setSpeed(1.0f);
        generation.setSilenceScale(0.2f);
        generation.setPhonemeCodepoints(codes);
        GeneratedAudio audio=tts.generateWithConfigAndCallback("",generation,samples->1);
        if(audio==null||audio.getSamples()==null||audio.getSamples().length==0)throw new Exception("The offline voice generated no audio.");
        if(sampleRate<0)sampleRate=audio.getSampleRate();
        if(sampleRate!=audio.getSampleRate())throw new Exception("Offline voice sample rate changed between segments.");
        float[] samples=audio.getSamples();
        ByteBuffer pcm=ByteBuffer.allocate(samples.length*2).order(ByteOrder.LITTLE_ENDIAN);
        for(float sample:samples){float clipped=Math.max(-1f,Math.min(1f,sample));pcm.putShort((short)Math.round(clipped*32767f));}
        byte[] bytes=pcm.array();wav.write(bytes);dataBytes+=bytes.length;
        if(dataBytes>1500000000L)throw new Exception("Generated speech is too long for a standard WAV file.");
      }
      if(sampleRate<1||dataBytes==0)throw new Exception("No speech audio was generated.");
      wav.seek(0);wav.write(wavHeader(sampleRate,dataBytes));wav.getFD().sync();
      return output;
    }catch(Exception e){output.delete();throw e;}
  }

  private static ArrayList<String> split(String text,int max){
    ArrayList<String> chunks=new ArrayList<>();String normalized=text.replace('\r',' ').trim();StringBuilder current=new StringBuilder();
    String[] sentences=normalized.split("(?<=[.!?;:])\\s+|\\n+");
    for(String sentence:sentences){String s=sentence.trim();if(s.isEmpty())continue;
      while(s.length()>max){int cut=s.lastIndexOf(' ',max);if(cut<max/2)cut=max;String part=s.substring(0,cut).trim();if(current.length()>0){chunks.add(current.toString());current.setLength(0);}chunks.add(part);s=s.substring(cut).trim();}
      if(current.length()>0&&current.length()+1+s.length()>max){chunks.add(current.toString());current.setLength(0);}
      if(current.length()>0)current.append(' ');current.append(s);
    }
    if(current.length()>0)chunks.add(current.toString());return chunks;
  }

  private static byte[] wavHeader(int rate,long bytes){
    ByteBuffer b=ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN);
    b.put(new byte[]{'R','I','F','F'}).putInt((int)(36+bytes)).put(new byte[]{'W','A','V','E'});
    b.put(new byte[]{'f','m','t',' '}).putInt(16).putShort((short)1).putShort((short)1);
    b.putInt(rate).putInt(rate*2).putShort((short)2).putShort((short)16);
    b.put(new byte[]{'d','a','t','a'}).putInt((int)bytes);return b.array();
  }

  private static void copyAsset(Context context,String asset,File target)throws Exception{
    try(InputStream in=context.getAssets().open(asset);FileOutputStream out=new FileOutputStream(target)){
      byte[] b=new byte[65536];int n;while((n=in.read(b))!=-1)out.write(b,0,n);out.flush();
    }
  }

  public synchronized void release(){if(engine!=null){engine.release();engine=null;}}
}
