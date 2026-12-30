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
import java.io.InputStream;

/** Bundled offline British male TTS using sherpa-onnx and the Apache-2.0 Southern English Male voice. */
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

  public synchronized File synthesize(Context context,String text) throws Exception {
    if(text==null||text.trim().isEmpty())throw new Exception("There is no response text to read.");
    if(text.length()>12000)throw new Exception("Response exceeds the offline voice single-pass limit; Android TTS fallback will read the full response.");
    OfflineTts tts=engine(context);
    PiperPhonemizeResult phonemes=PiperPhonemizeKt.piperPhonemizeText(text,tts.getLang());
    if(phonemes==null)throw new Exception("Could not phonemize the response text.");
    int[][] codes;
    try {
      int count=phonemes.getNumSentences();
      codes=new int[count][];
      for(int i=0;i<count;i++)codes[i]=phonemes.getPhonemes(i);
    } finally { phonemes.close(); }
    GenerationConfig generation=new GenerationConfig();
    generation.setSid(0); // Speaker 0 is a male voice in this model.
    generation.setSpeed(1.0f);
    generation.setPhonemeCodepoints(codes);
    GeneratedAudio audio=tts.generateWithConfigAndCallback("",generation,samples->1);
    if(audio==null||audio.getSamples()==null||audio.getSamples().length==0)throw new Exception("The offline voice generated no audio.");
    File output=File.createTempFile("chromium-voice-",".wav",context.getCacheDir());
    if(!audio.save(output.getAbsolutePath())){output.delete();throw new Exception("Could not save generated speech audio.");}
    return output;
  }

  private static void copyAsset(Context context,String asset,File target)throws Exception{
    try(InputStream in=context.getAssets().open(asset);FileOutputStream out=new FileOutputStream(target)){
      byte[] b=new byte[65536];int n;while((n=in.read(b))!=-1)out.write(b,0,n);out.flush();
    }
  }

  public synchronized void release(){
    if(engine!=null){engine.release();engine=null;}
  }
}
