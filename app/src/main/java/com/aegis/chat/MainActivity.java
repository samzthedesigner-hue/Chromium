package com.aegis.chat;

import android.app.*;import android.content.*;import android.speech.tts.TextToSpeech;import java.util.Locale;import android.graphics.Color;import android.graphics.Bitmap;import android.graphics.BitmapFactory;import android.graphics.drawable.GradientDrawable;import android.os.*;import android.view.*;import android.view.inputmethod.InputMethodManager;import android.widget.*;import org.json.*;import java.io.*;import java.util.concurrent.CountDownLatch;

/** Chromium chat shell. Existing dark visual language retained; navigation exposes core workspaces. */
public class MainActivity extends Activity {
 private SharedPreferences prefs;private Store store;private LibraryStore library;private TaskQueue tasks;private LinearLayout root,feed;private ScrollView scroll;private EditText input;private TextView status;private Button send;private Agent agent;private TextToSpeech tts;private OfflineVoice offlineVoice;private android.media.MediaPlayer speechPlayer;private File speechFile;private PopupWindow drawer;private final java.util.ArrayList<String> pendingAttachments=new java.util.ArrayList<>();private JSONArray history=new JSONArray();private String chatId;private File pendingCameraFile;private LinearLayout attachmentTray;private ProgressBar importProgress;private int importingCount=0;private volatile int speechRequest=0;
 @Override public void onCreate(Bundle b){super.onCreate(b);prefs=getSharedPreferences("cfg",MODE_PRIVATE);try{if(prefs.getString("key","").length()>0&&new VaultStore(this).get("groq_api_key").isEmpty()){new VaultStore(this).put("groq_api_key",prefs.getString("key",""));prefs.edit().remove("key").apply();}}catch(Exception ignored){}tts=new TextToSpeech(this,status-> {if(status==TextToSpeech.SUCCESS){tts.setLanguage(Locale.UK);applyInstalledVoice();}});offlineVoice=new OfflineVoice(this);store=new Store(this);library=new LibraryStore(store);tasks=new TaskQueue(this,store);build();newChat();if(groqKey().isEmpty())settings();}
 private void build(){root=new LinearLayout(this);root.setOrientation(LinearLayout.VERTICAL);root.setPadding(8,8,8,8);root.setBackgroundColor(Color.rgb(15,17,23));LinearLayout nav=new LinearLayout(this);nav.addView(button("☰",()->showDrawer()));TextView brand=new TextView(this);brand.setText("  CHROMIUM");brand.setTextColor(0xffe5e9f2);brand.setTextSize(20);brand.setGravity(Gravity.CENTER_VERTICAL);nav.addView(brand,new LinearLayout.LayoutParams(0,52,1));nav.addView(button("＋",()->newChat()));root.addView(nav);feed=new LinearLayout(this);feed.setOrientation(LinearLayout.VERTICAL);feed.setPadding(12,16,12,16);scroll=new ScrollView(this);scroll.addView(feed);root.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));status=new TextView(this);status.setTextColor(0xff9ca6b8);root.addView(status);importProgress=new ProgressBar(this,null,android.R.attr.progressBarStyleHorizontal);importProgress.setIndeterminate(true);importProgress.setVisibility(View.GONE);root.addView(importProgress,new LinearLayout.LayoutParams(-1,6));HorizontalScrollView attachmentScroll=new HorizontalScrollView(this);attachmentTray=new LinearLayout(this);attachmentTray.setOrientation(LinearLayout.HORIZONTAL);attachmentScroll.addView(attachmentTray);root.addView(attachmentScroll,new LinearLayout.LayoutParams(-1,-2));LinearLayout compose=new LinearLayout(this);input=new EditText(this);input.setTextColor(Color.WHITE);input.setHintTextColor(0xff8790a2);input.setHint("Message Chromium");input.setMaxLines(5);input.setSingleLine(false);input.setImeOptions(6);compose.addView(input,new LinearLayout.LayoutParams(0,-2,1));compose.addView(button("＋",()->attachmentMenu()));compose.addView(button("Mic",()->speech()));compose.addView(button("Speak",()->speakLast()));send=button("Send",()->send());compose.addView(send);root.addView(compose);setContentView(root);input.requestFocus();input.setOnEditorActionListener((v,action,event)->{if(action==android.view.inputmethod.EditorInfo.IME_ACTION_SEND){send();return true;}return false;});input.postDelayed(()->((android.view.inputmethod.InputMethodManager)getSystemService(INPUT_METHOD_SERVICE)).showSoftInput(input,android.view.inputmethod.InputMethodManager.SHOW_IMPLICIT),250);if(Build.VERSION.SDK_INT>=33&&checkSelfPermission("android.permission.POST_NOTIFICATIONS")!=android.content.pm.PackageManager.PERMISSION_GRANTED)requestPermissions(new String[]{"android.permission.POST_NOTIFICATIONS"},90);}
 private void showDrawer(){if(drawer!=null&&drawer.isShowing()){drawer.dismiss();return;}LinearLayout panel=new LinearLayout(this);panel.setOrientation(LinearLayout.VERTICAL);panel.setPadding(18,24,18,18);panel.setBackgroundColor(0xff171b25);String[] tabs={"New chat","Chats","Library","Research","Tasks","Activity log","Autonomy controls","Plugins & adapters","Memory","Vault","Settings"};String[] actions={"New","Chats","Library","Research","Tasks","Activity","Autonomy","Plugins","Memory","Vault","Settings"};for(int i=0;i<tabs.length;i++){final String action=actions[i];Button b=button(tabs[i],()->{drawer.dismiss();navigate(action);});panel.addView(b,new LinearLayout.LayoutParams(-1,-2));}panel.addView(button("Stop speech",()->{drawer.dismiss();stopSpeech();}),new LinearLayout.LayoutParams(-1,-2));drawer=new PopupWindow(panel,Math.min((int)(getResources().getDisplayMetrics().widthPixels*.78f),320),-1,true);drawer.setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(0xff171b25));drawer.setOutsideTouchable(true);drawer.setElevation(18);drawer.showAtLocation(root,Gravity.LEFT|Gravity.TOP,0,0);panel.setTranslationX(-320);panel.animate().translationX(0).setDuration(180).start();}
 private Button button(String s,Runnable r){Button b=new Button(this);b.setText(s);b.setAllCaps(false);b.setOnClickListener(v->r.run());return b;}
 private void navigate(String s){switch(s){case"New":newChat();break;case"Chats":showChats();break;case"Library":showLibrary();break;case"Research":research();break;case"Tasks":showTasks();break;case"Activity":showActivityLog();break;case"Autonomy":showAutonomySettings();break;case"Plugins":plugins();break;case"Memory":showMemory();break;case"Vault":vault();break;case"Settings":settings();}}
 private LinearLayout messageCard(boolean user){LinearLayout card=new LinearLayout(this);card.setOrientation(LinearLayout.VERTICAL);card.setPadding(18,14,18,14);GradientDrawable bg=new GradientDrawable();bg.setColor(user?0xff3446a5:0xff1c202b);bg.setCornerRadius(26);card.setBackground(bg);LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(-1,-2);p.gravity=user?Gravity.RIGHT:Gravity.LEFT;p.setMargins(user?48:0,8,user?0:28,8);feed.addView(card,p);return card;}
 private void bubble(String text,boolean user){LinearLayout card=messageCard(user);renderRich(card,text);scroll.post(()->scroll.fullScroll(View.FOCUS_DOWN));}
 private void persistMessage(String role,String text){try{history.put(new JSONObject().put("role",role).put("content",text));String title="New conversation";for(int i=0;i<history.length();i++){JSONObject item=history.optJSONObject(i);if(item!=null&&"user".equals(item.optString("role"))){title=item.optString("content","New conversation");break;}}title=title.length()>48?title.substring(0,48):title;store.saveChat(chatId,new JSONObject().put("title",title).put("messages",history));}catch(Exception e){status.setText("Chat save failed: "+e.getMessage());}}
 private void finishStreaming(LinearLayout card,String text){persistMessage("assistant",text);card.removeAllViews();renderRich(card,text);scroll.post(()->scroll.fullScroll(View.FOCUS_DOWN));}
 private void renderRich(LinearLayout parent,String text){String[] lines=text.split("\\n",-1);StringBuilder plain=new StringBuilder();for(int i=0;i<lines.length;){String line=lines[i];if(line.trim().startsWith("```")){flushPlain(parent,plain);String lang=line.trim().substring(3).trim();StringBuilder code=new StringBuilder();i++;while(i<lines.length&&!lines[i].trim().startsWith("```")){code.append(lines[i++]).append("\n");}if(i<lines.length)i++;TextView label=new TextView(this);label.setText(lang.isEmpty()?"Code":lang);label.setTextColor(0xff9ca6b8);label.setTextSize(11);parent.addView(label);if(lang.toLowerCase().startsWith("chart")){try{parent.addView(new MiniChartView(this,code.toString()));}catch(Exception ignored){}}else if(lang.equalsIgnoreCase("mermaid")){final String source=code.toString();parent.addView(button("Copy diagram source",()->{((android.content.ClipboardManager)getSystemService(CLIPBOARD_SERVICE)).setPrimaryClip(android.content.ClipData.newPlainText("Mermaid diagram",source));status.setText("Diagram source copied");}));parent.addView(new MermaidFlowView(this,source),new LinearLayout.LayoutParams(-1,-2));}else{final String source=code.toString();Button copy=button("Copy code",()->{((android.content.ClipboardManager)getSystemService(CLIPBOARD_SERVICE)).setPrimaryClip(android.content.ClipData.newPlainText("Code",source));status.setText("Code copied");});parent.addView(copy);if(lang.equalsIgnoreCase("python")||lang.equalsIgnoreCase("python3")||lang.equalsIgnoreCase("py")||lang.equalsIgnoreCase("javascript")||lang.equalsIgnoreCase("js"))parent.addView(button("Run locally",()->new Thread(()->{try{String result=(lang.equalsIgnoreCase("python")||lang.equalsIgnoreCase("python3")||lang.equalsIgnoreCase("py"))?CodeInterpreter.runPython(this,source):CodeInterpreter.runJavaScript(source);runOnUiThread(()->bubble("Local execution output:\n"+result,false));}catch(Exception e){runOnUiThread(()->bubble("Local execution error: "+e.getMessage(),false));}},"Chromium-Code-Runner").start()));TextView block=new TextView(this);block.setText(source);block.setTextColor(0xffe8edf7);block.setTextIsSelectable(true);block.setTypeface(android.graphics.Typeface.MONOSPACE);block.setPadding(12,10,12,10);block.setBackgroundColor(0xff252b38);parent.addView(block);}continue;}if(line.trim().startsWith("|")&&line.contains("|")){flushPlain(parent,plain);TableLayout table=new TableLayout(this);table.setStretchAllColumns(true);while(i<lines.length&&lines[i].trim().startsWith("|")&&lines[i].contains("|")){String row=lines[i++].trim();if(row.matches("\\|?\\s*:?-{2,}:?\\s*(\\|\\s*:?-{2,}:?\\s*)+\\|?"))continue;String[] cells=row.replaceAll("^\\|","").replaceAll("\\|$","").split("\\|",-1);TableRow tr=new TableRow(this);for(int c=0;c<cells.length;c++){TextView cell=new TextView(this);cell.setText(cells[c].trim());cell.setTextColor(0xfff1f3f8);cell.setTextSize(prefs.getInt("size",16)-1);cell.setPadding(10,8,10,8);cell.setBackgroundResource(android.R.drawable.dialog_holo_light_frame);if(table.getChildCount()==0)cell.setTypeface(null,android.graphics.Typeface.BOLD);tr.addView(cell,new TableRow.LayoutParams(0,-2,1));}table.addView(tr);}HorizontalScrollView hs=new HorizontalScrollView(this);hs.addView(table);parent.addView(hs);continue;}plain.append(line).append("\n");i++;}flushPlain(parent,plain);}
 private void flushPlain(LinearLayout parent,StringBuilder plain){if(plain.length()==0)return;TextView t=new TextView(this);t.setText(Markdown.render(plain.toString()));t.setTextColor(0xfff1f3f8);t.setTextSize(prefs.getInt("size",16));t.setTextIsSelectable(true);parent.addView(t);plain.setLength(0);}
 private void newChat(){if(agent!=null)return;history=new JSONArray();chatId=String.valueOf(System.currentTimeMillis());feed.removeAllViews();LinearLayout hero=new LinearLayout(this);hero.setOrientation(LinearLayout.VERTICAL);hero.setGravity(Gravity.CENTER);hero.setPadding(12,48,12,48);ImageView logo=new ImageView(this);logo.setImageResource(R.drawable.chromium_icon);hero.addView(logo,new LinearLayout.LayoutParams(88,88));TextView title=new TextView(this);title.setText("Chromium");title.setTextColor(0xfff1f3f8);title.setTextSize(25);title.setGravity(Gravity.CENTER);hero.addView(title);TextView subtitle=new TextView(this);subtitle.setText("Your assistant. Your tools. Your workspace.");subtitle.setTextColor(0xff9ca6b8);subtitle.setGravity(Gravity.CENTER);hero.addView(subtitle);feed.addView(hero,new LinearLayout.LayoutParams(-1,-2));}
 private void add(String role,String text){persistMessage(role,text);bubble(text,role.equals("user"));}
 private void send(){
  if(agent!=null){agent.cancel();status.setText("Stopping…");return;}
  String text=input.getText().toString().trim();
  if(text.isEmpty()&&pendingAttachments.isEmpty())return;
  if(groqKey().isEmpty()){settings();return;}
  if(importingCount>0){status.setText("Wait for the selected files to finish importing.");return;}
  final java.util.ArrayList<String> attached=new java.util.ArrayList<>(pendingAttachments);
  pendingAttachments.clear();refreshAttachmentTray();input.setText("");
  String visible=text+(attached.isEmpty()?"":"\\n[Attachments: "+android.text.TextUtils.join(", ",attached)+"]");
  add("user",visible);send.setText("Stop");
  Agent a=agent=new Agent();
  final LinearLayout streamingCard=messageCard(false);
  final TextView streamingText=new TextView(this);streamingText.setTextColor(0xfff1f3f8);streamingText.setTextSize(prefs.getInt("size",16));streamingText.setTextIsSelectable(true);streamingCard.addView(streamingText);
  JSONArray snapshot;try{snapshot=new JSONArray(history.toString());}catch(org.json.JSONException e){agent=null;send.setText("Send");status.setText("Could not prepare chat history: "+e.getMessage());return;}
  Tools tool=new Tools(store,this::confirm);
  new Thread(()->{
    String answer;
    try{
      if(!attached.isEmpty()){
        StringBuilder context=new StringBuilder(text);
        for(String fileName:attached){
          try{
            File file=store.safe(store.library,fileName);String lower=fileName.toLowerCase();
            String extracted=(lower.endsWith(".png")||lower.endsWith(".jpg")||lower.endsWith(".jpeg")||lower.endsWith(".webp")||
              lower.endsWith(".pdf")||lower.endsWith(".mp4")||lower.endsWith(".mkv")||lower.endsWith(".mov")||lower.endsWith(".webm")||
              lower.endsWith(".3gp")||lower.endsWith(".3gpp")||lower.endsWith(".m4v")||lower.endsWith(".avi")||
              lower.endsWith(".mp3")||lower.endsWith(".m4a")||lower.endsWith(".aac")||lower.endsWith(".wav")||
              lower.endsWith(".ogg")||lower.endsWith(".flac")||lower.endsWith(".amr")||lower.endsWith(".oga")||
              lower.endsWith(".opus")||lower.endsWith(".aiff")||lower.endsWith(".aif")||lower.endsWith(".caf")||lower.endsWith(".m4b"))
              ?MediaAnalyzer.analyze(this,file):library.readText(fileName);
            context.append("\\n\\n[Attached file: ").append(fileName).append("]\\n")
              .append(extracted.length()>12000?extracted.substring(0,12000):extracted);
          }catch(Exception ex){
            context.append("\\n[Attached file ").append(fileName).append(" could not be read: ").append(ex.getMessage()).append("]");
          }
        }
        try{
          JSONObject replacement=new JSONObject().put("role","user").put("content",context.toString());
          snapshot.put(snapshot.length()-1,replacement);
        }catch(org.json.JSONException jsonError){throw new IllegalStateException("Could not prepare attached-file context.",jsonError);}
      }
      answer=a.run(prefs,store,tool,snapshot,new Agent.Listener(){
        @Override public void status(String value){runOnUiThread(()->status.setText(value));}
        @Override public void token(String chunk){runOnUiThread(()->{streamingText.append(chunk);scroll.post(()->scroll.fullScroll(View.FOCUS_DOWN));});}
      });
    }catch(Exception e){answer=a.cancelled?"Stopped.":"Error: "+e.getMessage();}
    String result=answer;
    runOnUiThread(()->{agent=null;send.setText("Send");status.setText("");finishStreaming(streamingCard,result);});
  },"Chromium-Chat").start();
 }
 private boolean confirm(String what){final CountDownLatch latch=new CountDownLatch(1);final boolean[] yes={false};runOnUiThread(()->new AlertDialog.Builder(this).setMessage(what).setPositiveButton("Confirm",(d,w)->yes[0]=true).setNegativeButton("Cancel",null).setOnDismissListener(d->latch.countDown()).show());try{latch.await();}catch(InterruptedException e){Thread.currentThread().interrupt();}return yes[0];}
 private void showChats(){File[] fs=store.chatList();String[] names=new String[fs.length];for(int i=0;i<fs.length;i++)try{names[i]=new JSONObject(Store.read(fs[i])).optString("title",fs[i].getName());}catch(Exception e){names[i]=fs[i].getName();}new AlertDialog.Builder(this).setTitle("Conversations").setItems(names,(d,i)->openChat(fs[i])).setPositiveButton("Close",null).show();}
 private void openChat(File f){try{history=new JSONObject(Store.read(f)).getJSONArray("messages");chatId=f.getName().replace(".json","");feed.removeAllViews();for(int i=0;i<history.length();i++){JSONObject m=history.getJSONObject(i);bubble(m.optString("content"),m.optString("role").equals("user"));}}catch(Exception e){status.setText("Could not open chat: "+e.getMessage());}}
 private void showLibrary(){File[] fs=library.list();String[] n=new String[fs.length+1];n[0]="⌕ Search Library";for(int i=0;i<fs.length;i++)n[i+1]=fs[i].getName();new AlertDialog.Builder(this).setTitle("Library · "+fs.length+" files").setItems(n,(d,i)->{if(i==0)searchLibrary();else preview(fs[i-1]);}).setNeutralButton("Folders",(d,w)->showLibraryFolders()).setPositiveButton("Import",(d,w)->pickFile()).setNegativeButton("Close",null).show();}
 private void refreshAttachmentTray(){if(attachmentTray==null)return;attachmentTray.removeAllViews();for(String name:new java.util.ArrayList<>(pendingAttachments)){LinearLayout chip=new LinearLayout(this);chip.setOrientation(LinearLayout.HORIZONTAL);chip.setGravity(Gravity.CENTER_VERTICAL);chip.setBackgroundColor(0xff252b38);Button open=button("📎 "+name,()->{try{previewAttachment(store.safe(store.library,name));}catch(Exception e){status.setText(e.getMessage());}});chip.addView(open);Button remove=button("×",()->{pendingAttachments.remove(name);refreshAttachmentTray();});chip.addView(remove);LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-2,-2);lp.setMargins(4,2,4,2);attachmentTray.addView(chip,lp);}if(importProgress!=null)importProgress.setVisibility(importingCount>0?View.VISIBLE:View.GONE);}
 private void previewAttachment(File file){try{String n=file.getName().toLowerCase();if(n.endsWith(".png")||n.endsWith(".jpg")||n.endsWith(".jpeg")||n.endsWith(".webp")){BitmapFactory.Options bounds=new BitmapFactory.Options();bounds.inJustDecodeBounds=true;BitmapFactory.decodeFile(file.getAbsolutePath(),bounds);BitmapFactory.Options o=new BitmapFactory.Options();int sample=1;while(Math.max(bounds.outWidth/sample,bounds.outHeight/sample)>1400)sample*=2;o.inSampleSize=sample;android.graphics.Bitmap bm=BitmapFactory.decodeFile(file.getAbsolutePath(),o);if(bm==null)throw new IOException("Could not preview image");ImageView image=new ImageView(this);image.setImageBitmap(bm);image.setAdjustViewBounds(true);ScrollView sc=new ScrollView(this);sc.addView(image);new AlertDialog.Builder(this).setTitle(file.getName()).setView(sc).setPositiveButton("Close",(d,w)->bm.recycle()).show();return;}if(n.endsWith(".mp4")||n.endsWith(".mkv")||n.endsWith(".mov")||n.endsWith(".webm")||n.endsWith(".3gp")||n.endsWith(".3gpp")||n.endsWith(".m4v")||n.endsWith(".avi")){VideoView video=new VideoView(this);video.setVideoPath(file.getAbsolutePath());android.widget.MediaController controls=new android.widget.MediaController(this);controls.setAnchorView(video);video.setMediaController(controls);AlertDialog videoDialog=new AlertDialog.Builder(this).setTitle(file.getName()).setView(video).setPositiveButton("Close",null).create();videoDialog.setOnDismissListener(d->video.stopPlayback());videoDialog.show();video.setOnPreparedListener(mp->video.start());return;}if(n.endsWith(".mp3")||n.endsWith(".m4a")||n.endsWith(".aac")||n.endsWith(".wav")||n.endsWith(".ogg")||n.endsWith(".flac")||n.endsWith(".amr")||n.endsWith(".oga")||n.endsWith(".opus")||n.endsWith(".aiff")||n.endsWith(".aif")||n.endsWith(".caf")||n.endsWith(".m4b")){LinearLayout box=new LinearLayout(this);box.setOrientation(LinearLayout.VERTICAL);TextView info=new TextView(this);info.setText("Preparing audio…");box.addView(info);final android.media.MediaPlayer player=new android.media.MediaPlayer();final Button[] playRef=new Button[1];playRef[0]=button("Play",()->{if(player.isPlaying()){player.pause();playRef[0].setText("Resume");}else{player.start();playRef[0].setText("Pause");}});playRef[0].setEnabled(false);box.addView(playRef[0]);player.setDataSource(file.getAbsolutePath());player.setOnPreparedListener(mp->{info.setText("Duration: "+(mp.getDuration()/1000)+" seconds");playRef[0].setEnabled(true);});player.setOnCompletionListener(mp->playRef[0].setText("Play again"));player.prepareAsync();AlertDialog dialog=new AlertDialog.Builder(this).setTitle(file.getName()).setView(box).setPositiveButton("Close",null).create();dialog.setOnDismissListener(d->player.release());dialog.show();return;}if(n.endsWith(".pdf")){android.os.ParcelFileDescriptor fd=android.os.ParcelFileDescriptor.open(file,android.os.ParcelFileDescriptor.MODE_READ_ONLY);android.graphics.pdf.PdfRenderer renderer=new android.graphics.pdf.PdfRenderer(fd);if(renderer.getPageCount()>0){android.graphics.pdf.PdfRenderer.Page page=renderer.openPage(0);float scale=Math.min(2f,1800f/Math.max(page.getWidth(),page.getHeight()));Bitmap bm=Bitmap.createBitmap(Math.max(1,(int)(page.getWidth()*scale)),Math.max(1,(int)(page.getHeight()*scale)),Bitmap.Config.ARGB_8888);page.render(bm,null,null,android.graphics.pdf.PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY);page.close();ImageView image=new ImageView(this);image.setImageBitmap(bm);image.setAdjustViewBounds(true);new AlertDialog.Builder(this).setTitle(file.getName()+" · page 1").setView(image).setPositiveButton("Close",(d,w)->bm.recycle()).show();}renderer.close();fd.close();return;}preview(file);}catch(Exception e){status.setText("Preview unavailable: "+e.getMessage());}}
 private void searchLibrary(){
  EditText query=new EditText(this);query.setHint("Search filenames and extracted document text");
  new AlertDialog.Builder(this).setTitle("Search Library").setView(query).setPositiveButton("Search",(d,w)->{
   String q=query.getText().toString().trim();
   new Thread(()->{
    try{
     String raw=library.searchText(q,16000);String[] lines=raw.split("\\n");java.util.ArrayList<String> names=new java.util.ArrayList<>(),rows=new java.util.ArrayList<>();
     for(String line:lines){int at=line.indexOf(": ");if(at<=0)continue;String name=line.substring(0,at);names.add(name);rows.add(line);}
     runOnUiThread(()->{
      if(rows.isEmpty()){new AlertDialog.Builder(this).setTitle("Library search").setMessage(raw).setPositiveButton("Close",null).show();return;}
      new AlertDialog.Builder(this).setTitle("Library results").setItems(rows.toArray(new String[0]),(x,index)->{try{preview(store.safe(store.library,names.get(index)));}catch(Exception openError){status.setText("Could not open Library result: "+openError.getMessage());}}).setPositiveButton("Close",null).show();
     });
    }catch(Exception e){runOnUiThread(()->status.setText("Library search failed: "+e.getMessage()));}
   },"Chromium-Library-Search").start();
  }).setNegativeButton("Cancel",null).show();
 }
 private void showLibraryFolders(){try{JSONArray folders=library.folders();String[] names=new String[folders.length()+1];names[0]="(Root)";for(int i=0;i<folders.length();i++)names[i+1]=folders.getString(i);new AlertDialog.Builder(this).setTitle("Library folders").setItems(names,(d,i)->showFolderContents(i==0?"":names[i])).setPositiveButton("Create folder",(d,w)->{EditText input=new EditText(this);input.setHint("Folder path (e.g. Work/Research)");new AlertDialog.Builder(this).setTitle("Create Library folder").setView(input).setPositiveButton("Create",(x,y)->{try{if(library.createFolder(input.getText().toString()))status.setText("Folder created.");else status.setText("Folder already exists.");showLibraryFolders();}catch(Exception e){status.setText(e.getMessage());}}).setNegativeButton("Cancel",null).show();}).setNegativeButton("Close",null).show();}catch(Exception e){status.setText(e.getMessage());}}
 private void showFolderContents(String folder){try{File[] fs=library.listInFolder(folder);String[] names=new String[fs.length];for(int i=0;i<fs.length;i++)names[i]=fs[i].getName();new AlertDialog.Builder(this).setTitle("Library · "+(folder.isEmpty()?"Root":folder)).setItems(names,(d,i)->preview(fs[i])).setPositiveButton("Close",null).setNeutralButton("Folders",(d,w)->showLibraryFolders()).show();}catch(Exception e){status.setText(e.getMessage());}}
 private void moveLibraryFile(File file){try{JSONArray folders=library.folders();String[] choices=new String[folders.length()+1];choices[0]="(Root)";for(int i=0;i<folders.length();i++)choices[i+1]=folders.getString(i);new AlertDialog.Builder(this).setTitle("Move "+file.getName()).setItems(choices,(d,i)->{try{library.moveToFolder(file.getName(),i==0?"":choices[i]);status.setText("Moved to "+choices[i]);showLibrary();}catch(Exception e){status.setText(e.getMessage());}}).setNegativeButton("Cancel",null).show();}catch(Exception e){status.setText(e.getMessage());}}
 private void preview(File f){try{String body=f.length()<4000000?library.readText(f.getName()):"File stored in Library ("+f.length()+" bytes).";new AlertDialog.Builder(this).setTitle(f.getName()).setMessage(body).setItems(new String[]{"Preview","Rename","Delete","Move to folder","Run OCR"},(d,choice)->{if(choice==0){previewAttachment(f);}else if(choice==1){EditText name=new EditText(this);name.setText(f.getName());new AlertDialog.Builder(this).setTitle("Rename Library item").setView(name).setPositiveButton("Save",(x,w)->{try{if(library.rename(f.getName(),name.getText().toString().trim())){status.setText("Renamed");showLibrary();}else status.setText("Rename failed");}catch(Exception e){status.setText(e.getMessage());}}).setNegativeButton("Cancel",null).show();}else if(choice==2){new AlertDialog.Builder(this).setMessage("Delete "+f.getName()+"?").setPositiveButton("Delete",(x,w)->{try{library.delete(f.getName());showLibrary();}catch(Exception e){status.setText(e.getMessage());}}).setNegativeButton("Cancel",null).show();}else if(choice==3){moveLibraryFile(f);}else new Thread(()->{try{String text=OcrProcessor.extract(this,f);runOnUiThread(()->new AlertDialog.Builder(this).setTitle("Extracted text").setMessage(text).setPositiveButton("Close",null).show());}catch(Exception e){runOnUiThread(()->status.setText("OCR failed: "+e.getMessage()));}}).start();}).setPositiveButton("Close",null).show();}catch(Exception e){status.setText(e.getMessage());}}
 private void attachmentMenu(){new AlertDialog.Builder(this).setTitle("Add to Library / conversation").setItems(new String[]{"Browse photos, files, audio or video","Take full-resolution photo / document page","Scan multi-page document to PDF"},(d,w)->{if(w==0)pickFile();else if(w==1)startCamera();else scanDocument();}).show();}
 private void scanDocument(){try{com.google.mlkit.vision.documentscanner.GmsDocumentScannerOptions options=new com.google.mlkit.vision.documentscanner.GmsDocumentScannerOptions.Builder().setGalleryImportAllowed(true).setPageLimit(30).setResultFormats(com.google.mlkit.vision.documentscanner.GmsDocumentScannerOptions.RESULT_FORMAT_JPEG,com.google.mlkit.vision.documentscanner.GmsDocumentScannerOptions.RESULT_FORMAT_PDF).setScannerMode(com.google.mlkit.vision.documentscanner.GmsDocumentScannerOptions.SCANNER_MODE_FULL).build();com.google.mlkit.vision.documentscanner.GmsDocumentScanning.getClient(options).getStartScanIntent(this).addOnSuccessListener(sender->{try{startIntentSenderForResult(sender,24,null,0,0,0);}catch(Exception e){status.setText("Could not open document scanner: "+e.getMessage());}}).addOnFailureListener(e->status.setText("Document scanner unavailable: "+e.getMessage()));}catch(Exception e){status.setText("Document scanner unavailable: "+e.getMessage());}}
 private void startCamera(){try{File dir=new File(getCacheDir(),"camera");if(!dir.exists()&&!dir.mkdirs())throw new IOException("Could not create camera folder");pendingCameraFile=File.createTempFile("capture-",".jpg",dir);android.net.Uri uri=androidx.core.content.FileProvider.getUriForFile(this,getPackageName()+".fileprovider",pendingCameraFile);Intent i=new Intent("android.media.action.IMAGE_CAPTURE");i.putExtra(android.provider.MediaStore.EXTRA_OUTPUT,uri);i.setClipData(android.content.ClipData.newUri(getContentResolver(),"Camera capture",uri));i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION|Intent.FLAG_GRANT_WRITE_URI_PERMISSION);startActivityForResult(i,23);}catch(Exception e){if(pendingCameraFile!=null)pendingCameraFile.delete();pendingCameraFile=null;status.setText("Camera unavailable: "+e.getMessage());}}
 private void pickFile(){Intent i=new Intent(Intent.ACTION_OPEN_DOCUMENT);i.setType("*/*");i.addCategory(Intent.CATEGORY_OPENABLE);i.putExtra(Intent.EXTRA_ALLOW_MULTIPLE,true);startActivityForResult(i,21);}
 @Override protected void onActivityResult(int req,int res,Intent data){super.onActivityResult(req,res,data);if(req==24){if(res==RESULT_OK&&data!=null){try{com.google.mlkit.vision.documentscanner.GmsDocumentScanningResult scan=com.google.mlkit.vision.documentscanner.GmsDocumentScanningResult.fromActivityResultIntent(data);if(scan!=null){java.util.List<com.google.mlkit.vision.documentscanner.GmsDocumentScanningResult.Page> pages=scan.getPages();if(pages!=null)for(com.google.mlkit.vision.documentscanner.GmsDocumentScanningResult.Page page:pages)importUri(page.getImageUri());com.google.mlkit.vision.documentscanner.GmsDocumentScanningResult.Pdf pdf=scan.getPdf();if(pdf!=null)importUri(pdf.getUri());status.setText("Scanned pages imported to Chromium Library.");}}catch(Exception e){status.setText("Could not import scanned document: "+e.getMessage());}}return;}if(req==23){try{if(res==RESULT_OK&&pendingCameraFile!=null&&pendingCameraFile.exists()&&pendingCameraFile.length()>0){String name="camera-"+System.currentTimeMillis()+".jpg";try(InputStream photo=new FileInputStream(pendingCameraFile)){library.importFile(name,photo,"image/jpeg");}pendingAttachments.add(name);refreshAttachmentTray();status.setText("Full-resolution photo attached. OCR and image analysis will run when sent.");}else if(res==RESULT_OK&&data!=null&&data.getExtras()!=null){android.graphics.Bitmap bm=(android.graphics.Bitmap)data.getExtras().get("data");if(bm!=null){ByteArrayOutputStream bytes=new ByteArrayOutputStream();bm.compress(android.graphics.Bitmap.CompressFormat.JPEG,90,bytes);String name="camera-preview-"+System.currentTimeMillis()+".jpg";library.importFile(name,new ByteArrayInputStream(bytes.toByteArray()),"image/jpeg");pendingAttachments.add(name);refreshAttachmentTray();status.setText("Camera preview attached.");}}}catch(Exception e){status.setText("Camera import failed: "+e.getMessage());}finally{if(pendingCameraFile!=null)pendingCameraFile.delete();pendingCameraFile=null;}return;}if(req==22&&res==RESULT_OK&&data!=null){java.util.ArrayList<String> a=data.getStringArrayListExtra("android.speech.extra.RESULTS");if(a!=null&&!a.isEmpty())input.setText(a.get(0));return;}if(req==21&&res==RESULT_OK&&data!=null)try{if(data.getClipData()!=null){for(int x=0;x<data.getClipData().getItemCount();x++)importUri(data.getClipData().getItemAt(x).getUri());}else if(data.getData()!=null)importUri(data.getData());status.setText("Importing selected items…");}catch(Exception e){status.setText("Import failed: "+e.getMessage());}}
 private void importUri(android.net.Uri u){String name="file-"+System.currentTimeMillis();android.database.Cursor cursor=getContentResolver().query(u,null,null,null,null);if(cursor!=null){try{int ix=cursor.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME);if(ix>=0&&cursor.moveToFirst())name=cursor.getString(ix);}catch(Exception ignored){}finally{cursor.close();}}try{File existing=store.safe(store.library,name);if(existing.exists()){int dot=name.lastIndexOf('.');name=(dot>0?name.substring(0,dot):name)+"-"+System.currentTimeMillis()+(dot>0?name.substring(dot):"");}}catch(Exception ignored){}final String finalName=name;final String mime=getContentResolver().getType(u);importingCount++;refreshAttachmentTray();status.setText("Importing "+finalName+"…");new Thread(()->{try{InputStream in=getContentResolver().openInputStream(u);if(in==null)throw new IOException("Could not open selected file");library.importFile(finalName,in,mime);runOnUiThread(()->{pendingAttachments.add(finalName);importingCount=Math.max(0,importingCount-1);refreshAttachmentTray();status.setText("Attached "+finalName);});}catch(Exception e){runOnUiThread(()->{importingCount=Math.max(0,importingCount-1);refreshAttachmentTray();status.setText("Import failed: "+e.getMessage());});}},"Chromium-Library-Import").start();}
 private void research(){
  LinearLayout box=new LinearLayout(this);box.setOrientation(LinearLayout.VERTICAL);
  EditText title=new EditText(this);title.setHint("Research title");
  EditText prompt=new EditText(this);prompt.setHint("Research objectives");
  EditText delay=new EditText(this);delay.setHint("Start after (hours)");delay.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);
  EditText project=new EditText(this);project.setHint("Project / workspace (optional)");
  EditText dependencies=new EditText(this);dependencies.setHint("Depends on task IDs (comma-separated, optional)");
  Spinner cadence=new Spinner(this);cadence.setAdapter(new ArrayAdapter<String>(this,android.R.layout.simple_spinner_dropdown_item,new String[]{"Once","Daily","Weekly"}));
  Spinner priority=new Spinner(this);priority.setAdapter(new ArrayAdapter<String>(this,android.R.layout.simple_spinner_dropdown_item,new String[]{"Normal priority","Low priority","High priority","Urgent priority"}));
  box.addView(title);box.addView(prompt);box.addView(delay);box.addView(cadence);box.addView(priority);box.addView(project);box.addView(dependencies);
  new AlertDialog.Builder(this).setTitle("Schedule research / task").setView(box).setPositiveButton("Queue",(d,w)->{
    try{
      long hours=delay.getText().length()==0?0:Long.parseLong(delay.getText().toString());
      if(hours<0||hours>43800)throw new Exception("Start delay must be between now and five years from now.");
      String repeat=cadence.getSelectedItemPosition()==1?"daily":cadence.getSelectedItemPosition()==2?"weekly":"once";
      String[] priorities={"normal","low","high","urgent"};String priorityValue=priorities[priority.getSelectedItemPosition()];
      JSONArray deps=new JSONArray();String rawDeps=dependencies.getText().toString().trim();
      if(!rawDeps.isEmpty())for(String dep:rawDeps.split(",")){String value=dep.trim();if(!value.isEmpty())deps.put(value);}
      JSONObject task=tasks.enqueue(title.getText().toString(),prompt.getText().toString(),
        System.currentTimeMillis()+Math.max(0,hours)*3600000L+5000,repeat,priorityValue,deps,project.getText().toString().trim());
      status.setText("Task queued: "+task.optString("id")+" · "+priorityValue);
      showTasks();
    }catch(Exception e){status.setText(e.getMessage());}
  }).setNegativeButton("Cancel",null).show();
 }
 private void showAutonomySettings(){
  AutonomyManager manager=new AutonomyManager(this);
  String[] options={"Change autonomy mode","Manage tool permissions","Manage project permissions","Manage task permissions"};
  String message="Current mode: "+manager.mode().toUpperCase(Locale.US)+"\n\nManual: approve every tool action; unattended tasks pause.\nAssisted: safe research tools run automatically; consequential actions require approval.\nAutonomous: explicitly allowed actions can run unattended.\nScheduled: queued schedules run under the same scoped permissions.";
  new AlertDialog.Builder(this).setTitle("Autonomy controls").setMessage(message).setItems(options,(d,index)->{
    if(index==0)chooseAutonomyMode(manager);else if(index==1)chooseToolPermission(manager);else if(index==2)chooseProjectPermission(manager);else chooseTaskPermission(manager);
  }).setNegativeButton("Close",null).show();
 }
 private void chooseAutonomyMode(AutonomyManager manager){
  String[] labels={"Manual","Assisted","Autonomous","Scheduled"};
  String[] values={AutonomyManager.MANUAL,AutonomyManager.ASSISTED,AutonomyManager.AUTONOMOUS,AutonomyManager.SCHEDULED};
  new AlertDialog.Builder(this).setTitle("Choose autonomy mode").setSingleChoiceItems(labels,java.util.Arrays.asList(values).indexOf(manager.mode()),(d,index)->{
    try{manager.setMode(values[index]);status.setText("Autonomy mode set to "+labels[index]+".");d.dismiss();if(!AutonomyManager.MANUAL.equals(values[index]))status.append(" Resume tasks paused by Manual mode from the Tasks screen.");}
    catch(Exception e){status.setText(e.getMessage());}
  }).setNegativeButton("Cancel",null).show();
 }
 private void chooseToolPermission(AutonomyManager manager){
  String[] tools={"memory_list","memory_consolidate","list_files","read_file","write_file","append_file","delete_file","fetch_url","web_search","image_search","save_image","calculate","run_code","csv_summary","csv_read","xlsx_read","xlsx_set_cell","csv_edit","docx_replace_text","json_query","library_search","ocr_file","pdf_info","pdf_rotate","pdf_merge","pdf_add_text","analyze_media","schedule_task","list_tasks","cancel_task","pause_task","resume_task","list_library","library_duplicates","library_folders","library_import_workspace","library_create_folder","library_list_folder","library_move_file","library_dedupe","remember","memory_forget"};
  new AlertDialog.Builder(this).setTitle("Choose a built-in tool").setItems(tools,(d,index)->choosePermission(manager,"tool","",tools[index])).setNegativeButton("Close",null).show();
 }
 private void chooseProjectPermission(AutonomyManager manager){
  EditText project=new EditText(this);project.setHint("Project name");
  new AlertDialog.Builder(this).setTitle("Project permissions").setView(project).setPositiveButton("Next",(d,w)->{String name=project.getText().toString().trim();if(name.isEmpty()){status.setText("Enter a project name.");return;}chooseScopedTool(manager,"project",name);}).setNegativeButton("Cancel",null).show();
 }
 private void chooseTaskPermission(AutonomyManager manager){
  try{JSONArray list=tasks.list();String[] labels=new String[list.length()];for(int i=0;i<list.length();i++){JSONObject t=list.getJSONObject(i);labels[i]=t.optString("title")+" · "+t.optString("id");}
   new AlertDialog.Builder(this).setTitle("Choose a task").setItems(labels,(d,index)->{try{chooseScopedTool(manager,"task",list.getJSONObject(index).optString("id"));}catch(Exception e){status.setText(e.getMessage());}}).setNegativeButton("Close",null).show();
  }catch(Exception e){status.setText(e.getMessage());}
 }
 private void chooseScopedTool(AutonomyManager manager,String scopeType,String scope){
  EditText tool=new EditText(this);tool.setHint("Built-in tool name, e.g. web_search");
  new AlertDialog.Builder(this).setTitle(scopeType+" tool permission").setView(tool).setPositiveButton("Next",(d,w)->choosePermission(manager,scopeType,scope,tool.getText().toString().trim())).setNegativeButton("Cancel",null).show();
 }
 private void choosePermission(AutonomyManager manager,String scopeType,String scope,String tool){
  boolean readOnly=AutonomyManager.isReadOnlyTool(tool);
  String[] choices=readOnly?new String[]{"Read (no approval)","Confirm each use","Allow automatically","Deny"}:new String[]{"Confirm each use","Allow automatically","Deny"};
  new AlertDialog.Builder(this).setTitle(tool+" · "+scopeType).setItems(choices,(d,index)->{
   String permission=readOnly?(index==0?"read":index==1?"confirm":index==2?"allow":"deny"):(index==0?"confirm":index==1?"allow":"deny");
   try{if("tool".equals(scopeType))manager.setToolPermission(tool,permission);else if("project".equals(scopeType))manager.setProjectPermission(scope,tool,permission);else manager.setTaskPermission(scope,tool,permission);status.setText("Permission saved: "+scopeType+" "+scope+" · "+tool+" = "+permission);}
   catch(Exception e){status.setText("Permission change rejected: "+e.getMessage());}
  }).setNegativeButton("Cancel",null).show();
 }

 private void showActivityLog(){
  try{
    JSONArray events=new ActivityLog(store).recent(120);String[] rows=new String[events.length()];
    java.text.SimpleDateFormat fmt=new java.text.SimpleDateFormat("MMM d HH:mm:ss",Locale.getDefault());
    for(int i=0;i<events.length();i++){JSONObject e=events.getJSONObject(i);rows[i]=fmt.format(new java.util.Date(e.optLong("at")))+" · "+e.optString("actor")+" · "+e.optString("event")+" · "+e.optString("resource");}
    new AlertDialog.Builder(this).setTitle("Activity log · "+events.length()+" recent events").setItems(rows,(d,i)->{try{JSONObject event=events.getJSONObject(i);new AlertDialog.Builder(this).setTitle(event.optString("event")).setMessage(event.toString(2)).setPositiveButton("Close",null).show();}catch(Exception ignored){}}).setNeutralButton("Clear log",(d,w)->new AlertDialog.Builder(this).setMessage("Clear the saved activity history?").setPositiveButton("Clear",(x,y)->{try{new ActivityLog(store).clear();status.setText("Activity log cleared.");}catch(Exception e){status.setText(e.getMessage());}}).setNegativeButton("Cancel",null).show()).setNegativeButton("Close",null).show();
  }catch(Exception e){status.setText("Could not open activity log: "+e.getMessage());}
 }
 private void showTasks(){try{JSONArray a=tasks.list();String[] rows=new String[a.length()];for(int i=0;i<a.length();i++){JSONObject t=a.getJSONObject(i);rows[i]=t.optString("title")+" · "+t.optString("priority","normal")+" · "+t.optString("state")+" · "+new java.util.Date(t.optLong("runAt"));}new AlertDialog.Builder(this).setTitle("Task queue").setItems(rows,(d,i)->{try{JSONObject t=a.getJSONObject(i);JSONObject details=new JSONObject(t.toString());details.remove("messages");String id=t.optString("id"),state=t.optString("state");boolean paused="paused".equals(state),terminal="completed".equals(state)||"cancelled".equals(state);String control=terminal?"Delete record":paused?"Resume task":"Pause task";new AlertDialog.Builder(this).setTitle(t.optString("title")).setMessage(details.toString(2)).setPositiveButton("Close",null).setNeutralButton(control,(x,w)->{try{if(terminal){tasks.remove(id);status.setText("Task record deleted.");}else if(paused){status.setText(tasks.resume(id)?"Task resumed.":"Task could not be resumed.");}else{status.setText(tasks.pause(id)?"Task paused.":"Task could not be paused.");}showTasks();}catch(Exception e){status.setText(e.getMessage());}}).setNegativeButton(terminal?"Done":"Cancel task",(x,w)->{if(!terminal)try{tasks.remove(id);status.setText("Task cancellation requested.");showTasks();}catch(Exception e){status.setText(e.getMessage());}}).show();}catch(Exception e){status.setText(e.getMessage());}}).setPositiveButton("Schedule task",(d,w)->research()).setNegativeButton("Close",null).show();}catch(Exception e){status.setText(e.getMessage());}}
 private void plugins(){
  LinearLayout b=new LinearLayout(this);b.setOrientation(LinearLayout.VERTICAL);
  EditText q=field(b,"Search plugins and adapters","e.g. maps, calendar, project management");
  EditText u=field(b,"Install manifest URL (HTTPS JSON)","");
  new AlertDialog.Builder(this).setTitle("Plugins & adapters").setView(b)
   .setPositiveButton("Search catalogue",(d,w)->{String query=q.getText().toString();new Thread(()->{
    try{
     JSONArray results=new PluginManager(this,store).searchResults(query);
     if(results.length()==0){runOnUiThread(()->new AlertDialog.Builder(this).setTitle("No plugin results").setMessage("No matching results were found. Try a more specific service or API name.").setPositiveButton("Close",null).show());return;}
     String[] rows=new String[results.length()];
     for(int i=0;i<results.length();i++){JSONObject item=results.getJSONObject(i);rows[i]=(item.optString("kind","rest").equals("mcp")?"MCP · ":"REST adapter · ")+item.optString("title")+"\n"+item.optString("url");}
     runOnUiThread(()->new AlertDialog.Builder(this).setTitle("Plugin catalogue · select to install").setItems(rows,(x,index)->{
      JSONObject item=results.optJSONObject(index);if(item==null)return;
      String url=item.optString("url"),title=item.optString("title"),description=item.optString("description","");
      new AlertDialog.Builder(this).setTitle(title).setMessage(item.optString("description","")+"\n\n"+("mcp".equals(item.optString("kind"))?"Remote MCP endpoint: "+url+"\nChromium connects using Streamable HTTP and does not download server code.":"REST adapter manifest: "+url+"\nOnly install a trusted JSON manifest; adapter definitions cannot execute downloaded code."))
       .setPositiveButton("Install plugin",(a,z)->new Thread(()->{
        try{JSONObject installed=new PluginManager(this,store).installFromSearchResult(item);JSONArray available="mcp".equals(installed.optString("kind"))?installed.optJSONArray("tools"):installed.optJSONArray("actions");int count=available==null?0:available.length();runOnUiThread(()->status.setText("Installed plugin: "+installed.optString("name",installed.optString("id"))+" · "+count+" "+("mcp".equals(installed.optString("kind"))?"tools":"actions")+(installed.has("discoveryError")?" · bind Vault credentials and refresh tools":"")));}
        catch(Exception e){runOnUiThread(()->status.setText("Install failed: "+e.getMessage()));}
       }).start())
       .setNeutralButton("Copy URL",(a,z)->{((android.content.ClipboardManager)getSystemService(CLIPBOARD_SERVICE)).setPrimaryClip(android.content.ClipData.newPlainText("Adapter manifest URL",url));status.setText("Manifest URL copied.");})
       .setNegativeButton("Back",null).show();
     }).setNegativeButton("Close",null).show());
    }catch(Exception e){runOnUiThread(()->status.setText("Plugin search failed: "+e.getMessage()));}
   }).start();})
   .setNeutralButton("Install manifest",(d,w)->{String manifestUrl=u.getText().toString().trim();new Thread(()->{
    try{JSONObject m=new PluginManager(this,store).install(manifestUrl);runOnUiThread(()->status.setText("Installed adapter: "+m.optString("name",m.optString("id"))));}
    catch(Exception e){runOnUiThread(()->status.setText("Install failed: "+e.getMessage()));}
   }).start();})
   .setNegativeButton("Installed adapters",(d,w)->{
    try{
     JSONArray a=new PluginManager(this,store).installed();String[] names=new String[a.length()];
     for(int i=0;i<a.length();i++){JSONObject item=a.getJSONObject(i);names[i]=(item.optBoolean("enabled",true)?"● ":"○ ")+item.optString("name",item.optString("id"));}
     new AlertDialog.Builder(this).setTitle("Installed plugins & adapters").setItems(names,(x,y)->showAdapterOptions(a.optJSONObject(y))).setPositiveButton("Close",null).show();
    }catch(Exception e){status.setText(e.getMessage());}
   }).show();
 }
 private void showAdapterOptions(JSONObject adapter){
  if(adapter==null)return;
  String id=adapter.optString("id"),bound=adapter.optString("credentialKey","");
  boolean enabled=adapter.optBoolean("enabled",true),mcp="mcp".equals(adapter.optString("kind"));
  StringBuilder details=new StringBuilder(enabled?"Enabled":"Disabled");
  details.append(bound.isEmpty()?"\nNo legacy Vault credential bound":"\nLegacy Vault credential: "+bound);
  details.append("\nConnection: ").append(adapter.optString("connectionState","installed"));
  if(mcp){
    String endpoint=adapter.optString("url","");
    try{details.append("\nRemote endpoint: ").append(new java.net.URL(endpoint).getHost());}catch(Exception ignored){}
    JSONArray headers=adapter.optJSONArray("remoteHeaders");
    if(headers!=null&&headers.length()>0){details.append("\nAuthentication headers:");for(int i=0;i<headers.length();i++){JSONObject h=headers.optJSONObject(i);if(h!=null)details.append("\n• ").append(h.optString("name",""));}}
    JSONObject bindings=adapter.optJSONObject("credentialBindings");
    if(bindings!=null){java.util.Iterator<String> it=bindings.keys();while(it.hasNext()){String header=it.next();details.append("\nBound ").append(header).append(": ").append(bindings.optString(header));}}
  }
  JSONArray actions=mcp?adapter.optJSONArray("tools"):adapter.optJSONArray("actions");
  if(actions!=null){details.append("\n\nAvailable ").append(mcp?"MCP tools":"actions").append(":");for(int i=0;i<actions.length();i++){JSONObject action=actions.optJSONObject(i);if(action!=null){details.append("\n• ").append(action.optString("name"));if(!mcp){details.append(" [").append(action.optString("method","GET")).append("]");try{details.append(" → ").append(new java.net.URL(action.optString("url")).getHost());}catch(Exception ignored){}}details.append(" — ").append(action.optString("description",""));}}}
  if(adapter.has("discoveryError"))details.append("\n\nDiscovery: ").append(adapter.optString("discoveryError"));
  java.util.ArrayList<String> choices=new java.util.ArrayList<>();
  choices.add("Bind / change Vault credential");
  choices.add(enabled?"Disable plugin":"Enable plugin");
  choices.add("Update plugin");
  if(mcp){choices.add("Manage tool permissions");choices.add("Test connection / refresh tools");}
  else{choices.add("Test connection");choices.add("Manage action permissions");}
  choices.add("Remove plugin");
  new AlertDialog.Builder(this).setTitle(adapter.optString("name",id)).setMessage(details.toString()).setItems(choices.toArray(new String[0]),(d,w)->{
    if(w==0)bindAdapterCredential(id);
    else if(w==1){try{new PluginManager(this,store).setEnabled(id,!enabled);status.setText(enabled?"Plugin disabled.":"Plugin enabled. New chats will have its tools.");}catch(Exception e){status.setText(e.getMessage());}}
    else if(w==2){status.setText("Updating plugin…");new Thread(()->{try{JSONObject updated=new PluginManager(this,store).update(id);runOnUiThread(()->{status.setText("Plugin updated.");showAdapterOptions(updated);});}catch(Exception e){runOnUiThread(()->status.setText("Plugin update failed: "+e.getMessage()));}},"Chromium-Plugin-Update").start();}
    else if(mcp&&w==3)manageMcpToolPermissions(id);
    else if(mcp&&w==4)testAdapterConnection(id);
    else if(!mcp&&w==3)testAdapterConnection(id);
    else if(!mcp&&w==4)manageRestActionPermissions(id);
    else new AlertDialog.Builder(this).setMessage("Remove plugin "+id+"?").setPositiveButton("Remove",(x,y)->{try{new PluginManager(this,store).remove(id);status.setText("Plugin removed.");}catch(Exception e){status.setText(e.getMessage());}}).setNegativeButton("Cancel",null).show();
  }).setNegativeButton("Close",null).show();
 }
 private void testAdapterConnection(String id){
  status.setText("Testing plugin connection…");
  new Thread(()->{
    try{
      String result=new PluginManager(this,store).testConnection(id);
      runOnUiThread(()->status.setText(result));
    }catch(Exception e){
      runOnUiThread(()->status.setText("Plugin connection failed: "+e.getMessage()));
    }
  },"Chromium-Plugin-Test").start();
 }
 private void manageRestActionPermissions(String id){
  try{
    JSONObject manifest=new JSONObject(Store.read(store.safe(store.plugins,id+".json")));
    JSONArray actions=manifest.optJSONArray("actions");if(actions==null||actions.length()==0){status.setText("This adapter has no actions.");return;}
    String[] rows=new String[actions.length()];
    PluginManager manager=new PluginManager(this,store);
    for(int i=0;i<actions.length();i++){JSONObject action=actions.getJSONObject(i);String name=action.optString("name");rows[i]=name+" · "+manager.permissionForAction("adapter_"+id+"_"+name);}
    new AlertDialog.Builder(this).setTitle("Adapter action permissions").setItems(rows,(d,index)->{
      JSONObject action=actions.optJSONObject(index);if(action==null)return;
      String name=action.optString("name");boolean readOnly="GET".equalsIgnoreCase(action.optString("method","GET"));
      String[] choices=readOnly?new String[]{"Read-only background access","Confirm every use","Allow automatically","Deny"}:new String[]{"Confirm every use","Allow automatically","Deny"};
      new AlertDialog.Builder(this).setTitle(name).setItems(choices,(x,choice)->{
        String permission=readOnly?(choice==0?"read":choice==1?"confirm":choice==2?"allow":"deny"):(choice==0?"confirm":choice==1?"allow":"deny");
        try{manager.setActionPermission(id,name,permission);status.setText("Permission updated for "+name+".");}
        catch(Exception e){status.setText("Permission change rejected: "+e.getMessage());}
      }).setNegativeButton("Cancel",null).show();
    }).setNegativeButton("Close",null).show();
  }catch(Exception e){status.setText("Could not load adapter permissions: "+e.getMessage());}
 }

  private void manageMcpToolPermissions(String id){
  try{
    JSONObject manifest=new JSONObject(Store.read(store.safe(store.plugins,id+".json")));
    JSONArray tools=manifest.optJSONArray("tools");if(tools==null||tools.length()==0){status.setText("Discover MCP tools before changing permissions.");return;}
    String[] rows=new String[tools.length()];
    for(int i=0;i<tools.length();i++){JSONObject tool=tools.getJSONObject(i);rows[i]=tool.optString("name")+" — "+tool.optString("description","");}
    new AlertDialog.Builder(this).setTitle("MCP tool permissions").setItems(rows,(d,index)->{
      JSONObject tool=tools.optJSONObject(index);if(tool==null)return;
      String toolName=tool.optString("name");JSONObject annotations=tool.optJSONObject("annotations");
      boolean readOnly=annotations!=null&&annotations.optBoolean("readOnlyHint",false)&&!annotations.optBoolean("destructiveHint",false);
      String[] choices=readOnly?new String[]{"Confirm every use","Allow automatically","Read-only background access","Deny"}:new String[]{"Confirm every use","Allow automatically","Deny"};
      new AlertDialog.Builder(this).setTitle(toolName).setItems(choices,(x,choice)->{
        String permission=readOnly?(choice==0?"confirm":choice==1?"allow":choice==2?"read":"deny"):(choice==0?"confirm":choice==1?"allow":"deny");
        try{new PluginManager(this,store).setToolPermission(id,toolName,permission);status.setText("Permission updated for "+toolName+".");}
        catch(Exception e){status.setText("Permission change rejected: "+e.getMessage());}
      }).setNegativeButton("Cancel",null).show();
    }).setNegativeButton("Close",null).show();
  }catch(Exception e){status.setText("Could not load MCP permissions: "+e.getMessage());}
 }
 private void bindAdapterCredential(String id){
  String[] names=new VaultStore(this).names();
  if(names.length==0){status.setText("Save a credential in Vault before binding it to a plugin.");vault();return;}
  try{
    JSONObject manifest=new JSONObject(Store.read(store.safe(store.plugins,id+".json")));
    if("mcp".equals(manifest.optString("kind"))){
      JSONArray remoteHeaders=manifest.optJSONArray("remoteHeaders");
      java.util.ArrayList<String> headerNames=new java.util.ArrayList<>();
      if(remoteHeaders!=null)for(int i=0;i<remoteHeaders.length();i++){JSONObject h=remoteHeaders.optJSONObject(i);if(h!=null){String header=h.optString("name","").trim();if(McpClient.isSafeCredentialHeader(header)&&!headerNames.contains(header))headerNames.add(header);}}
      if(headerNames.isEmpty())headerNames.add("Authorization");
      String[] headers=headerNames.toArray(new String[0]);
      new AlertDialog.Builder(this).setTitle("Choose authentication header").setItems(headers,(d,headerIndex)->
        new AlertDialog.Builder(this).setTitle("Choose Vault credential for "+headers[headerIndex]).setItems(names,(x,credentialIndex)->
          new AlertDialog.Builder(this).setMessage("Bind the encrypted Vault entry "+names[credentialIndex]+" to "+headers[headerIndex]+"?")
            .setPositiveButton("Bind",(a,z)->{
              PluginManager manager=new PluginManager(this,store);
              try{manager.bindMcpCredential(id,headers[headerIndex],names[credentialIndex]);status.setText("MCP credential bound. Discovering tools…");}
              catch(Exception e){status.setText("Could not bind MCP credential: "+e.getMessage());return;}
              new Thread(()->{try{JSONObject refreshed=manager.refreshMcpTools(id);runOnUiThread(()->status.setText("Connected · discovered "+refreshed.optJSONArray("tools").length()+" MCP tools."));}
                catch(Exception e){runOnUiThread(()->status.setText("Credential saved; connection failed: "+e.getMessage()));}},"Chromium-MCP-Discovery").start();
            }).setNegativeButton("Cancel",null).show()
        ).setNegativeButton("Cancel",null).show()
      ).setNegativeButton("Cancel",null).show();
      return;
    }
  }catch(Exception e){status.setText("Could not inspect plugin credentials: "+e.getMessage());return;}
  new AlertDialog.Builder(this).setTitle("Choose Vault credential").setItems(names,(d,i)->
    new AlertDialog.Builder(this).setMessage("Bind "+names[i]+" to this plugin? The secret stays encrypted in Vault and is sent only to its configured HTTPS endpoint when an authenticated action runs.")
      .setPositiveButton("Bind",(x,y)->{try{new PluginManager(this,store).bindCredential(id,names[i]);status.setText("Vault credential bound to plugin.");}
        catch(Exception e){status.setText("Could not bind credential: "+e.getMessage());}})
      .setNegativeButton("Cancel",null).show()
  ).setNegativeButton("Cancel",null).show();
 }
 private void vault(){LinearLayout b=new LinearLayout(this);b.setOrientation(LinearLayout.VERTICAL);EditText n=field(b,"Credential name (e.g. github)","");EditText v=field(b,"Secret / API token","");v.setInputType(android.text.InputType.TYPE_CLASS_TEXT|android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD);new AlertDialog.Builder(this).setTitle("Secure Vault").setView(b).setPositiveButton("Save",(d,w)->{try{new VaultStore(this).put(n.getText().toString().trim(),v.getText().toString());status.setText("Credential encrypted and saved.");}catch(Exception e){status.setText("Vault error: "+e.getMessage());}}).setNeutralButton("List saved names",(d,w)->new AlertDialog.Builder(this).setTitle("Vault entries").setItems(new VaultStore(this).names(),(x,y)->new AlertDialog.Builder(this).setMessage("Delete credential "+new VaultStore(this).names()[y]+"?").setPositiveButton("Delete",(z,k)->new VaultStore(this).delete(new VaultStore(this).names()[y])).setNegativeButton("Cancel",null).show()).show()).setNegativeButton("Cancel",null).show();}
 private void showMemory(){try{JSONArray a=new MemoryStore(store).list();String[] rows=new String[a.length()];for(int i=0;i<a.length();i++)rows[i]=a.getJSONObject(i).optString("fact");new AlertDialog.Builder(this).setTitle("Persistent memory").setItems(rows,(d,i)->new AlertDialog.Builder(this).setMessage("Delete this memory?").setPositiveButton("Delete",(x,w)->{try{new MemoryStore(store).forget(a.getJSONObject(i).optString("id"));showMemory();}catch(Exception e){status.setText(e.getMessage());}}).setNegativeButton("Cancel",null).show()).setNeutralButton("Consolidate duplicates",(d,w)->{try{int removed=new MemoryStore(store).consolidate();status.setText("Consolidated "+removed+" duplicate memory fact(s).");showMemory();}catch(Exception e){status.setText(e.getMessage());}}).setPositiveButton("Close",null).show();}catch(Exception e){status.setText(e.getMessage());}}
 private void applyInstalledVoice(){if(tts==null)return;String wanted=prefs.getString("tts_voice","");if(wanted.isEmpty())return;try{for(android.speech.tts.Voice v:tts.getVoices())if(wanted.equals(v.getName())){tts.setVoice(v);return;}}catch(Exception ignored){}}
 private void chooseVoice(){if(tts==null){status.setText("Speech engine is still starting.");return;}try{java.util.ArrayList<android.speech.tts.Voice> voices=new java.util.ArrayList<>();for(android.speech.tts.Voice v:tts.getVoices())if(v.getLocale()!=null&&"en".equalsIgnoreCase(v.getLocale().getLanguage()))voices.add(v);if(voices.isEmpty()){status.setText("No installed English TTS voices found. Install an English voice in Android Text-to-Speech settings.");return;}String[] names=new String[voices.size()];for(int i=0;i<voices.size();i++){android.speech.tts.Voice v=voices.get(i);names[i]=v.getName()+" · "+v.getLocale().toLanguageTag()+(v.isNetworkConnectionRequired()?" · network":" · local");}new AlertDialog.Builder(this).setTitle("Installed English voices").setItems(names,(d,i)->{android.speech.tts.Voice v=voices.get(i);if(tts.setVoice(v)==TextToSpeech.SUCCESS){prefs.edit().putString("tts_voice",v.getName()).putString("tts_engine","android").apply();status.setText("Speech voice selected: "+v.getName());tts.speak("Hello Sir. This is a preview of the selected voice.",TextToSpeech.QUEUE_FLUSH,null,"chromium-voice-preview");}else status.setText("Could not select this voice.");}).setNegativeButton("Cancel",null).show();}catch(Exception e){status.setText("Could not list speech voices: "+e.getMessage());}}
 private void speakLast(){stopSpeechPlayback();final int request=++speechRequest;String last="";for(int i=history.length()-1;i>=0;i--){JSONObject m=history.optJSONObject(i);if(m!=null&&"assistant".equals(m.optString("role"))){last=m.optString("content");break;}}if(last.isEmpty())return;final String text=last;if("android".equals(prefs.getString("tts_engine","offline_american_male"))){if(tts!=null)tts.speak(text,TextToSpeech.QUEUE_FLUSH,null,"chromium-last");return;}status.setText("Generating speech locally with the bundled American male voice…");new Thread(()->{try{if(request!=speechRequest)return;File wav=offlineVoice.synthesize(text);runOnUiThread(()->{if(request!=speechRequest){wav.delete();return;}playOfflineSpeech(wav);});}catch(Exception e){runOnUiThread(()->{if(request!=speechRequest)return;status.setText("Bundled voice unavailable; using Android speech: "+e.getMessage());if(tts!=null)tts.speak(text,TextToSpeech.QUEUE_FLUSH,null,"chromium-last-fallback");});}},"Chromium-Offline-TTS").start();}
 private void playOfflineSpeech(File wav){stopSpeechPlayback();speechFile=wav;try{android.media.MediaPlayer player=new android.media.MediaPlayer();speechPlayer=player;player.setDataSource(wav.getAbsolutePath());player.setOnPreparedListener(mp->{status.setText("Reading aloud · offline American male voice");mp.start();});player.setOnCompletionListener(mp->{mp.release();if(speechPlayer==mp)speechPlayer=null;wav.delete();if(speechFile==wav)speechFile=null;status.setText("Finished reading response.");});player.setOnErrorListener((mp,what,extra)->{mp.release();if(speechPlayer==mp)speechPlayer=null;wav.delete();if(speechFile==wav)speechFile=null;status.setText("Offline voice playback failed.");return true;});player.prepareAsync();}catch(Exception e){wav.delete();if(speechFile==wav)speechFile=null;status.setText("Could not play generated speech: "+e.getMessage());}}
 private void stopSpeechPlayback(){if(offlineVoice!=null)offlineVoice.cancel();if(speechPlayer!=null){try{speechPlayer.stop();}catch(Exception ignored){}try{speechPlayer.release();}catch(Exception ignored){}speechPlayer=null;}if(speechFile!=null){speechFile.delete();speechFile=null;}}
 private void stopSpeech(){speechRequest++;stopSpeechPlayback();if(tts!=null)tts.stop();status.setText("Speech stopped.");}
 private void chooseSpeechEngine(){new AlertDialog.Builder(this).setTitle("Speech voice").setItems(new String[]{"Bundled American male (Joe) · offline","Android installed English voices"},(d,w)->{if(w==0){prefs.edit().putString("tts_engine","offline_american_male").apply();status.setText("Bundled American male (Joe) voice selected.");speakLast();}else{prefs.edit().putString("tts_engine","android").apply();chooseVoice();}}).setNegativeButton("Cancel",null).show();}
 private void speech(){if(Build.VERSION.SDK_INT>=23&&checkSelfPermission("android.permission.RECORD_AUDIO")!=android.content.pm.PackageManager.PERMISSION_GRANTED){requestPermissions(new String[]{"android.permission.RECORD_AUDIO"},91);return;}try{Intent i=new Intent("android.speech.action.RECOGNIZE_SPEECH");i.putExtra("android.speech.extra.LANGUAGE_MODEL","free_form");i.putExtra("android.speech.extra.PROMPT","Speak to Chromium");startActivityForResult(i,22);}catch(Exception e){status.setText("Speech recognition unavailable on this device.");}}
 @Override public void onRequestPermissionsResult(int requestCode,String[] permissions,int[] grantResults){super.onRequestPermissionsResult(requestCode,permissions,grantResults);if(requestCode==91){if(grantResults.length>0&&grantResults[0]==android.content.pm.PackageManager.PERMISSION_GRANTED)speech();else if(status!=null)status.setText("Microphone permission was denied; dictation is unavailable.");}}
 private void settings(){LinearLayout box=new LinearLayout(this);box.setOrientation(LinearLayout.VERTICAL);EditText key=field(box,"Groq API key",groqKey());key.setInputType(android.text.InputType.TYPE_CLASS_TEXT|android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD);EditText model=field(box,"Model ID",prefs.getString("agent_model","openai/gpt-oss-20b"));TextView modelInfo=new TextView(this);modelInfo.setText("The selected Groq model must support function/tool calling. openai/gpt-oss-20b is the tested default.");modelInfo.setTextColor(0xff9ca6b8);box.addView(modelInfo);box.addView(button("Choose speech voice",()->chooseSpeechEngine()));box.addView(button("Load models available to this Groq key",()->new Thread(()->{try{JSONArray a=GroqModels.list(groqKey());String[] ids=new String[a.length()];for(int i=0;i<a.length();i++)ids[i]=a.getJSONObject(i).optString("id");runOnUiThread(()->new AlertDialog.Builder(this).setTitle("Groq models · account availability and limits apply").setItems(ids,(d,w)->model.setText(ids[w])).setNegativeButton("Close",null).show());}catch(Exception e){runOnUiThread(()->status.setText("Could not load models: "+e.getMessage()));}}).start()));EditText name=field(box,"Assistant name",prefs.getString("name","Chromium"));EditText custom=field(box,"Assistant instructions",prefs.getString("custom","You are Chromium, be loyal, gentle and calm, address the user as Sir."));new AlertDialog.Builder(this).setTitle("Settings").setView(box).setPositiveButton("Save",(d,w)->{try{new VaultStore(this).put("groq_api_key",key.getText().toString().trim());prefs.edit().remove("key").putString("agent_model",model.getText().toString().trim()).putString("name",name.getText().toString().trim()).putString("custom",custom.getText().toString()).apply();status.setText("Settings saved.");}catch(Exception e){status.setText("Vault save failed: "+e.getMessage());}}).setNegativeButton("Cancel",null).show();}
 @Override protected void onDestroy(){speechRequest++;stopSpeechPlayback();if(offlineVoice!=null)offlineVoice.release();if(tts!=null){tts.stop();tts.shutdown();}super.onDestroy();}
 private String groqKey(){try{return new VaultStore(this).get("groq_api_key");}catch(Exception e){return prefs.getString("key","");}}
 private EditText field(LinearLayout b,String hint,String value){EditText e=new EditText(this);e.setHint(hint);e.setText(value);b.addView(e);return e;}
}
