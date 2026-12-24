/* SPDX-License-Identifier: GPL-3.0-or-later */
package com.osfans.trime.share;

import android.app.*;
import android.content.*;
import android.net.Uri;
import android.os.*;
import android.text.*;
import android.view.*;
import android.widget.*;
import com.osfans.trime.Config;
import com.osfans.trime.R;
import com.osfans.trime.TrimeService;
import com.osfans.trime.core.Rime;
import com.osfans.trime.ui.*;
import java.io.*;
import java.util.*;
import java.util.concurrent.*;

/** Native online library, sharing the local resource import and history flow. */
public final class OnlineSchemaActivity extends Activity {
    private final ExecutorService io=Executors.newSingleThreadExecutor(r->new Thread(r,"online-schema-library"));
    private final Handler main=new Handler(Looper.getMainLooper());
    private HomeAppearance ui;
    private File cache;
    private LinearLayout task;
    private TextView taskTitle,taskStatus,empty;
    private ProgressBar progress;
    private Button taskAction;
    private ListView list;
    private ArrayAdapter<OnlineSchemaCatalog.Item> adapter;
    private ListView downloadsList;
    private LinearLayout categoryButtons,downloadsSummary;
    private TextView downloadsInfo;
    private Button downloadsClear;
    private ArrayAdapter<OnlineSchemaCache.Entry> downloadsAdapter;
    private final List<OnlineSchemaCache.Entry> downloads=new ArrayList<>();
    private String downloadsQuery="";
    private boolean downloadsLoading;
    private int downloadsGeneration;
    private OnlineSchemaDownloads.Job observedDownload;
    private OnlineSchemaDownloads.State observedDownloadState;
    private final List<OnlineSchemaCatalog.Item> catalog=new ArrayList<>();
    private final Map<String,List<String>> installed=new HashMap<>();
    private final Set<String> installedRepositories=new HashSet<>();
    private EditText search;
    private String filter="全部";
    private boolean plumMode;
    private boolean githubMode;
    private Spinner directory,githubSort;
    private LinearLayout githubControls;
    private HorizontalScrollView categoryBar;
    private Button githubAction,githubMore;
    private String githubQuery="",githubStatus="输入关键词后点击搜索，查找 GitHub 公开仓库",libraryQuery="",githubDraft="";
    private int githubPage;
    private int githubResultSort;
    private boolean githubBusy,githubHasMore;
    private OnlineSchemaRepository.Cancellation githubCancellation,inspectionCancellation;
    private final Map<String,GitHubSchemaSearch.Repository> githubRepositories=new HashMap<>();
    private int catalogGeneration;
    private PlumRecipes.Catalog plumCatalog;
    private boolean loading,destroyed,visible,packing;
    private boolean importPinned;
    private boolean pendingCachedImport;
    private final Runnable poll=new Runnable(){public void run(){if(!visible||destroyed)return;updateTask();main.postDelayed(this,400);}};
    @Override public void onCreate(Bundle state){
        setTheme(Build.VERSION.SDK_INT>=29?android.R.style.Theme_DeviceDefault_DayNight:android.R.style.Theme_DeviceDefault);requestWindowFeature(Window.FEATURE_NO_TITLE);super.onCreate(state);
        cache=new File(getCacheDir(),"online-schemas");cache.mkdirs();ui=new HomeAppearance(this,getIntent().getBooleanExtra(ResourceShareActivity.EXTRA_DYNAMIC_COLOR,false));
        plumMode=getSharedPreferences("online-schemas",0).getBoolean("plum_mode",false);
        int mode=getSharedPreferences("online-schemas",0).getInt("directory_mode",plumMode?1:0);plumMode=mode==1;githubMode=mode==2;
        if(state!=null){filter=state.getString("filter","全部");libraryQuery=state.getString("library_query","");githubDraft=state.getString("github_draft","");downloadsQuery=state.getString("downloads_query","");pendingCachedImport=state.getBoolean("pending_cached_import",false);}
        build();if(state!=null){search.setText(state.getString("query",""));githubSort.setSelection(state.getInt("github_sort",0));}updateDirectory();loadCatalog(false);
        if(githubMode&&!downloadsMode()&&state!=null&&state.getBoolean("github_searched",false)&&state.getString("query","").trim().equals(state.getString("github_query","")))runGitHubSearch(false);
    }
    @Override protected void onResume(){super.onResume();visible=true;main.post(poll);readInstalled();if(downloadsMode())refreshDownloads();}
    @Override protected void onPause(){visible=false;main.removeCallbacks(poll);super.onPause();}
    @Override protected void onDestroy(){destroyed=true;if(!packing)releaseImport();cancelDiscovery();main.removeCallbacksAndMessages(null);io.shutdown();super.onDestroy();}
    @Override protected void onSaveInstanceState(Bundle state){super.onSaveInstanceState(state);state.putBoolean("pending_cached_import",pendingCachedImport);state.putString("query",search.getText().toString());state.putString("filter",filter);state.putString("github_query",githubQuery);state.putBoolean("github_searched",githubPage>0||githubBusy);state.putString("github_draft",githubMode&&!downloadsMode()?search.getText().toString():githubDraft);state.putString("library_query",githubMode||downloadsMode()?libraryQuery:search.getText().toString());state.putString("downloads_query",downloadsMode()?search.getText().toString():downloadsQuery);state.putInt("github_sort",githubSort.getSelectedItemPosition());}
    private void build(){
        LinearLayout root=column();root.setBackgroundColor(ui.page);root.setFocusableInTouchMode(true);
        Toolbar bar=new Toolbar(this);bar.setTitle("在线下载");bar.setTitleTextColor(ui.ink);bar.setBackgroundColor(ui.surface);bar.setNavigationIcon(R.drawable.ic_baseline_arrow_back_24);bar.setNavigationContentDescription("返回");bar.setNavigationOnClickListener(v->finish());root.addView(bar,new LinearLayout.LayoutParams(-1,ui.dp(56)));
        bar.getMenu().add("添加 GitHub 仓库").setOnMenuItemClickListener(m->{customRepository();return true;});
        bar.getMenu().add("导入东风破配方").setOnMenuItemClickListener(m->{customPlum();return true;});
        bar.getMenu().add("GitHub 全站搜索").setOnMenuItemClickListener(m->{if(downloadsMode()&&githubMode)selectFilter("全部");directory.setSelection(2);return true;});
        bar.getMenu().add("已下载").setOnMenuItemClickListener(m->{showDownloads();return true;});
        bar.getMenu().add("刷新目录").setOnMenuItemClickListener(m->{loadCatalog();return true;});
        bar.getMenu().add("设置目录源").setOnMenuItemClickListener(m->{catalogSource();return true;});
        LinearLayout header=column();header.setPadding(ui.dp(16),ui.dp(12),ui.dp(16),0);root.addView(header);
        directory=new Spinner(this);ArrayAdapter<String> directories=new ArrayAdapter<>(this,android.R.layout.simple_spinner_item,new String[]{"预置方案","东风破官方方案","GitHub 全站搜索"});directories.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);directory.setAdapter(directories);directory.setSelection(githubMode?2:plumMode?1:0);header.addView(directory,new LinearLayout.LayoutParams(-1,ui.dp(44)));
        directory.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener(){public void onNothingSelected(AdapterView<?> parent){}public void onItemSelected(AdapterView<?> parent,View view,int position,long id){if((githubMode?2:plumMode?1:0)==position)return;if(downloadsMode()){downloadsQuery=search.getText().toString();filter="全部";updateCategorySelection();}else if(githubMode)githubDraft=search.getText().toString();else libraryQuery=search.getText().toString();cancelDiscovery();githubMode=position==2;plumMode=position==1;getSharedPreferences("online-schemas",0).edit().putBoolean("plum_mode",plumMode).putInt("directory_mode",position).apply();search.setText(githubMode?githubDraft:libraryQuery);updateDirectory();loadCatalog(false);}});
        search=input("搜索方案、作者或输入方式");header.addView(search,new LinearLayout.LayoutParams(-1,ui.dp(46)));
        githubControls=row();githubAction=button("搜索",()->{if(githubBusy)cancelGitHubSearch();else runGitHubSearch(false);});githubControls.addView(githubAction);githubSort=new Spinner(this);ArrayAdapter<String> sorts=new ArrayAdapter<>(this,android.R.layout.simple_spinner_item,new String[]{"最佳匹配","星标最多","最近更新"});sorts.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);githubSort.setAdapter(sorts);githubControls.addView(githubSort,new LinearLayout.LayoutParams(0,ui.dp(48),1));header.addView(githubControls);
        githubSort.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener(){public void onNothingSelected(AdapterView<?> parent){}public void onItemSelected(AdapterView<?> parent,View view,int position,long id){if(githubMode&&githubPage>0&&position!=githubResultSort){githubHasMore=false;githubStatus="排序已修改，点击搜索更新结果";updateGitHubControls();}}});
        HorizontalScrollView categories=new HorizontalScrollView(this);categoryBar=categories;categories.setHorizontalScrollBarEnabled(false);LinearLayout chips=row();categoryButtons=chips;
        for(String category:new String[]{"全部","已下载","已安装","拼音","双拼","形码","注音","方言","其他语言","方案集","扩展资源","其他"}){Button button=button(category,()->selectFilter(category));button.setTag(category);button.setBackground(ui.shape(category.equals(filter)?ui.soft:0,10,0));chips.addView(button);}
        categories.addView(chips);header.addView(categories);
        task=column();task.setPadding(ui.dp(14),ui.dp(12),ui.dp(14),ui.dp(10));task.setBackground(ui.shape(ui.surface,14,ui.outline));header.addView(task,new LinearLayout.LayoutParams(-1,-2));
        taskTitle=ui.text("",15,ui.ink,true);taskStatus=ui.text("",12,ui.muted,false);task.addView(taskTitle);task.addView(taskStatus);
        progress=new ProgressBar(this,null,android.R.attr.progressBarStyleHorizontal);task.addView(progress,new LinearLayout.LayoutParams(-1,ui.dp(6)));
        taskAction=button("",this::taskAction);ui.clickable(taskAction,ui.soft,10,0,v->taskAction());task.addView(taskAction);task.setVisibility(View.GONE);
        empty=ui.text("正在加载方案目录…",14,ui.muted,false);empty.setPadding(ui.dp(16),ui.dp(18),ui.dp(16),ui.dp(12));root.addView(empty);
        downloadsSummary=column();downloadsSummary.setPadding(ui.dp(16),0,ui.dp(16),ui.dp(8));downloadsInfo=ui.text("",12,ui.muted,false);downloadsSummary.addView(downloadsInfo);downloadsClear=button("清理全部缓存",this::confirmClearDownloads);downloadsSummary.addView(downloadsClear);root.addView(downloadsSummary);downloadsSummary.setVisibility(View.GONE);
        list=new ListView(this);list.setDivider(null);list.setSelector(android.R.color.transparent);list.setPadding(ui.dp(16),0,ui.dp(16),0);root.addView(list,new LinearLayout.LayoutParams(-1,0,1));
        LinearLayout footer=column();githubMore=button("加载更多",()->runGitHubSearch(true));footer.addView(githubMore);list.addFooterView(footer,null,false);githubMore.setVisibility(View.GONE);
        adapter=new ArrayAdapter<OnlineSchemaCatalog.Item>(this,android.R.layout.simple_list_item_1){
            @Override public View getView(int position,View recycled,ViewGroup parent){
                OnlineSchemaCatalog.Item item=getItem(position);LinearLayout wrapper=column();wrapper.setPadding(0,0,0,ui.dp(10));
                LinearLayout card=row();card.setPadding(ui.dp(14),ui.dp(14),ui.dp(14),ui.dp(14));wrapper.addView(ui.listCard(card,14));
                TextView icon=ui.text(item.name.substring(0,item.name.offsetByCodePoints(0,1)),22,ui.accent,true);icon.setGravity(Gravity.CENTER);icon.setBackground(ui.shape(ui.soft,12,0));card.addView(icon,new LinearLayout.LayoutParams(ui.dp(44),ui.dp(44)));
                LinearLayout text=column();LinearLayout.LayoutParams textParams=new LinearLayout.LayoutParams(0,-2,1);textParams.leftMargin=ui.dp(12);card.addView(text,textParams);
                GitHubSchemaSearch.Repository repository=githubMode?githubRepositories.get(item.id):null;
                text.addView(ui.text(repository==null?item.name:repository.fullName,16,ui.ink,true));TextView description=ui.text(item.description,12,ui.muted,false);description.setMaxLines(2);description.setEllipsize(TextUtils.TruncateAt.END);text.addView(description);
                String metadata=repository==null?item.category+" · "+item.author+(installed.containsKey(item.id)?" · 已安装":""):"★ "+repository.stars+" · 更新 "+(repository.updated.length()>=10?repository.updated.substring(0,10):"未知")+(repository.fork?" · Fork":"")+(installedRepositories.contains(repository.fullName.toLowerCase(Locale.ROOT))?" · 已安装":" · 待检查");
                text.addView(ui.text(metadata,11,installed.containsKey(item.id)?ui.success:ui.muted,false));
                TextView arrow=ui.text("›",24,ui.muted,false);card.addView(arrow);return wrapper;
            }
        };list.setAdapter(adapter);list.setOnItemClickListener((p,v,index,id)->{if(index>=adapter.getCount())return;OnlineSchemaCatalog.Item item=adapter.getItem(index);GitHubSchemaSearch.Repository repository=githubMode?githubRepositories.get(item.id):null;if(repository==null)details(item);else inspectRepository(repository);});
        downloadsList=new ListView(this);downloadsList.setDivider(null);downloadsList.setSelector(android.R.color.transparent);downloadsList.setPadding(ui.dp(16),0,ui.dp(16),0);root.addView(downloadsList,new LinearLayout.LayoutParams(-1,0,1));downloadsList.setVisibility(View.GONE);
        downloadsAdapter=new ArrayAdapter<OnlineSchemaCache.Entry>(this,android.R.layout.simple_list_item_1){
            @Override public View getView(int position,View recycled,ViewGroup parent){
                OnlineSchemaCache.Entry entry=getItem(position);LinearLayout wrapper=column();wrapper.setPadding(0,0,0,ui.dp(10));LinearLayout card=column();card.setPadding(ui.dp(14),ui.dp(14),ui.dp(14),ui.dp(14));wrapper.addView(ui.listCard(card,14));
                card.addView(ui.text(entry.label+" · "+android.text.format.Formatter.formatFileSize(OnlineSchemaActivity.this,entry.bytes),15,ui.ink,true));card.addView(ui.text(entry.path,12,ui.muted,false));TextView action=ui.text(OnlineSchemaLocal.canImport(entry)?"点击重新导入或删除":"点击查看或删除缓存",11,ui.accent,false);action.setPadding(0,ui.dp(6),0,0);card.addView(action);return wrapper;
            }
        };downloadsList.setAdapter(downloadsAdapter);downloadsList.setOnItemClickListener((p,v,index,id)->downloadActions(downloadsAdapter.getItem(index)));
        search.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH|android.view.inputmethod.EditorInfo.IME_FLAG_NO_EXTRACT_UI);search.setOnEditorActionListener((v,action,event)->{if(githubMode&&!downloadsMode()&&action==android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH){runGitHubSearch(false);return true;}return false;});
        search.addTextChangedListener(new TextWatcher(){public void beforeTextChanged(CharSequence s,int start,int count,int after){}public void onTextChanged(CharSequence s,int start,int before,int count){if(downloadsMode())applyFilter();else if(githubMode){if(!githubBusy&&!s.toString().trim().equals(githubQuery)){githubStatus="搜索词已修改，点击搜索更新结果";githubHasMore=false;}updateGitHubControls();}else applyFilter();}public void afterTextChanged(Editable e){}});
        setContentView(root);EdgeToEdge.apply(this,root);root.requestFocus();
    }
    private LinearLayout column(){LinearLayout layout=new LinearLayout(this);layout.setOrientation(LinearLayout.VERTICAL);return layout;}
    private LinearLayout row(){LinearLayout layout=new LinearLayout(this);layout.setGravity(Gravity.CENTER_VERTICAL);return layout;}
    private Button button(String title,Runnable action){Button b=new Button(this);b.setText(title);b.setAllCaps(false);b.setTextSize(13);b.setTextColor(ui.accent);b.setStateListAnimator(null);b.setMinWidth(0);b.setMinimumWidth(0);b.setPadding(ui.dp(16),0,ui.dp(16),0);b.setMinHeight(ui.dp(44));b.setOnClickListener(v->action.run());return b;}
    private EditText input(String hint){EditText text=new EditText(this);text.setHint(hint);text.setSingleLine(true);text.setTextSize(15);text.setTextColor(ui.ink);text.setHintTextColor(ui.muted);text.setPadding(ui.dp(12),0,ui.dp(12),0);text.setMinHeight(ui.dp(48));text.setBackground(ui.shape(ui.surface,10,ui.outline));return text;}
    private EditText addressInput(String hint){EditText text=input(hint);text.setInputType(android.text.InputType.TYPE_CLASS_TEXT|android.text.InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD|android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);text.setImeOptions(android.view.inputmethod.EditorInfo.IME_FLAG_NO_EXTRACT_UI);return text;}
    private AlertDialog.Builder dialog(){return new AlertDialog.Builder(this);}
    private void error(Exception e){if(!destroyed)dialog().setTitle("操作未完成").setMessage(e.getMessage()==null?e.toString():e.getMessage()).setPositiveButton("确定",null).show();}
    private void applyFilter(){
        boolean downloaded=downloadsMode();list.setVisibility(downloaded?View.GONE:View.VISIBLE);downloadsList.setVisibility(downloaded?View.VISIBLE:View.GONE);downloadsSummary.setVisibility(downloaded?View.VISIBLE:View.GONE);
        if(downloaded){applyDownloadsFilter();updateGitHubControls();return;}
        if(githubMode){adapter.setNotifyOnChange(false);adapter.clear();adapter.addAll(catalog);adapter.notifyDataSetChanged();empty.setText(githubStatus);updateGitHubControls();return;}
        adapter.setNotifyOnChange(false);adapter.clear();for(OnlineSchemaCatalog.Item item:catalog)if(item.matches(search.getText().toString().trim(),filter.equals("已安装")?"全部":filter)&&(!filter.equals("已安装")||installed.containsKey(item.id)))adapter.add(item);
        adapter.notifyDataSetChanged();empty.setText(adapter.isEmpty()?(loading?"正在加载方案目录…":"没有匹配的方案"):"选择方案包，下载后可选择要启用的输入方案");
    }
    private void loadCatalog(){if(downloadsMode())refreshDownloads();else if(githubMode)runGitHubSearch(false);else loadCatalog(true);}
    private void loadCatalog(boolean refresh){
        if(githubMode){++catalogGeneration;loading=false;catalog.clear();githubRepositories.clear();githubPage=0;githubHasMore=false;githubStatus="输入关键词后点击搜索，查找 GitHub 公开仓库。结果尚未验证，打开后检查安装方式。";applyFilter();return;}
        loading=true;int generation=++catalogGeneration;boolean official=plumMode;String address=official?PlumRecipes.OFFICIAL_URL:getSharedPreferences("online-schemas",0).getString("catalog","");
        catalog.clear();applyFilter();
        io.execute(()->{
            try{
                File local=new File(cache,"catalog-"+Integer.toHexString(address.hashCode())+(official?"-plum":"")+".txt");List<OnlineSchemaCatalog.Item> result;PlumRecipes.Catalog resolved=null;
                if(official&&!refresh){String text;try(InputStream in=local.isFile()?new FileInputStream(local):getAssets().open("plum-catalog.toml")){text=readCatalogText(in);}resolved=PlumRecipes.catalog(text,"rime/plum");result=resolved.items();}
                else if(address.isEmpty()){try(InputStream in=getAssets().open("online-schemas.json")){result=OnlineSchemaCatalog.read(in);}}
                else{
                    File temp=File.createTempFile("catalog-",".txt",cache);try{OnlineSchemaRepository.download(address,temp,new OnlineSchemaRepository.Cancellation(),(m,b,t)->{},512*1024);String text=OnlineSchemaRepository.readText(temp,512*1024);if(text.trim().startsWith("{")){try(InputStream in=new FileInputStream(temp)){result=OnlineSchemaCatalog.read(in);}}else{resolved=PlumRecipes.catalog(text,official?"rime/plum":address);result=resolved.items();}try(InputStream in=new FileInputStream(temp);OutputStream out=new FileOutputStream(local)){ResourceArchive.copy(in,out,512*1024,null);}}finally{temp.delete();}
                }
                List<OnlineSchemaCatalog.Item> entries=result;PlumRecipes.Catalog parsed=resolved;runOnUiThread(()->{if(destroyed||generation!=catalogGeneration)return;plumCatalog=parsed;catalog.clear();catalog.addAll(entries);loading=false;applyFilter();});
            }catch(Exception e){
                List<OnlineSchemaCatalog.Item> fallback=new ArrayList<>();PlumRecipes.Catalog resolved=null;
                try{File saved=new File(cache,"catalog-"+Integer.toHexString(address.hashCode())+(official?"-plum":"")+".txt");String text;try(InputStream in=new FileInputStream(saved)){text=readCatalogText(in);}if(text.trim().startsWith("{"))try(InputStream in=new FileInputStream(saved)){fallback=OnlineSchemaCatalog.read(in);}else{resolved=PlumRecipes.catalog(text,official?"rime/plum":address);fallback=resolved.items();}}
                catch(Exception ignored){try(InputStream in=getAssets().open(official?"plum-catalog.toml":"online-schemas.json")){if(official){resolved=PlumRecipes.catalog(readCatalogText(in),"rime/plum");fallback=resolved.items();}else fallback=OnlineSchemaCatalog.read(in);}catch(Exception ignoredAgain){}}
                List<OnlineSchemaCatalog.Item> entries=fallback;PlumRecipes.Catalog parsed=resolved;runOnUiThread(()->{if(destroyed||generation!=catalogGeneration)return;loading=false;plumCatalog=parsed;catalog.clear();catalog.addAll(entries);applyFilter();error(new IOException("目录刷新失败，已显示缓存或内置目录。\n"+e.getMessage()));});
            }
        });
    }
    private void updateDirectory(){categoryBar.setVisibility(githubMode&&!downloadsMode()?View.GONE:View.VISIBLE);githubControls.setVisibility(githubMode&&!downloadsMode()?View.VISIBLE:View.GONE);search.setHint(downloadsMode()?"搜索已下载文件":githubMode?"搜索方案名称、关键词或 owner/repo":"搜索方案、作者或输入方式");updateGitHubControls();}
    private void updateGitHubControls(){githubAction.setText(githubBusy?"取消搜索":"搜索");githubSort.setEnabled(!githubBusy);githubMore.setVisibility(githubMode&&!downloadsMode()&&githubHasMore?View.VISIBLE:View.GONE);githubMore.setEnabled(!githubBusy);if(githubMode&&!downloadsMode())empty.setText(githubStatus);}
    private void cancelDiscovery(){if(githubCancellation!=null)githubCancellation.cancel();if(inspectionCancellation!=null)inspectionCancellation.cancel();githubBusy=false;}
    private void cancelGitHubSearch(){if(githubCancellation!=null)githubCancellation.cancel();++catalogGeneration;githubBusy=false;githubStatus="搜索已取消，可修改关键词后重试";updateGitHubControls();}
    private void runGitHubSearch(boolean more){
        if(!githubMode||downloadsMode()||destroyed)return;String query=search.getText().toString().trim();try{GitHubSchemaSearch.query(query);}catch(IOException e){search.setError(e.getMessage());return;}
        if(more&&(!githubHasMore||!query.equals(githubQuery)||githubBusy||githubSort.getSelectedItemPosition()!=githubResultSort))return;
        if(githubCancellation!=null)githubCancellation.cancel();OnlineSchemaRepository.Cancellation cancel=new OnlineSchemaRepository.Cancellation();githubCancellation=cancel;int generation=++catalogGeneration,page=more?githubPage+1:1,sort=githubSort.getSelectedItemPosition();githubResultSort=sort;githubBusy=true;githubQuery=query;githubStatus="正在搜索 GitHub · 第 "+page+" 页…";if(!more){catalog.clear();githubRepositories.clear();githubHasMore=false;applyFilter();}updateGitHubControls();
        android.view.inputmethod.InputMethodManager ime=(android.view.inputmethod.InputMethodManager)getSystemService(INPUT_METHOD_SERVICE);if(ime!=null)ime.hideSoftInputFromWindow(search.getWindowToken(),0);
        io.execute(()->{try{GitHubSchemaSearch.Page result=new GitHubSchemaSearch(cache).search(query,sort,page,cancel);List<OnlineSchemaCatalog.Item> items=new ArrayList<>();Map<String,GitHubSchemaSearch.Repository> repositories=new LinkedHashMap<>();for(GitHubSchemaSearch.Repository repository:result.repositories){OnlineSchemaCatalog.Item item=repository.display();items.add(item);repositories.put(item.id,repository);}runOnUiThread(()->{if(destroyed||!githubMode||generation!=catalogGeneration)return;githubBusy=false;githubPage=page;githubHasMore=result.hasMore&&query.equals(search.getText().toString().trim());for(OnlineSchemaCatalog.Item item:items)if(!githubRepositories.containsKey(item.id))catalog.add(item);githubRepositories.putAll(repositories);githubStatus="找到 "+result.total+" 个匹配仓库，已加载 "+catalog.size()+" 个"+(result.cached?" · 缓存":"")+(result.incomplete?"\nGitHub 返回的结果不完整，可缩小关键词重试":"")+"\n打开仓库检查可安装方案；最多可浏览前 1000 个结果"+(query.equals(search.getText().toString().trim())?"":"\n关键词已修改，点击搜索更新结果");applyFilter();});}
            catch(Exception e){runOnUiThread(()->{if(destroyed||!githubMode||generation!=catalogGeneration)return;githubBusy=false;githubStatus="搜索未完成："+(cancel.isCancelled()?"已取消":e.getMessage())+"\n点击搜索可重试";updateGitHubControls();});}
        });
    }
    private void inspectRepository(GitHubSchemaSearch.Repository repository){
        if(githubBusy){Toast.makeText(this,"请先完成或取消搜索",Toast.LENGTH_SHORT).show();return;}
        if(inspectionCancellation!=null)inspectionCancellation.cancel();OnlineSchemaRepository.Cancellation cancel=new OnlineSchemaRepository.Cancellation();inspectionCancellation=cancel;
        AlertDialog waiting=dialog().setTitle("检查仓库").setMessage("正在检查方案文件、东风破配方和发布包…").setNegativeButton("取消",(d,w)->cancel.cancel()).create();waiting.setOnCancelListener(d->cancel.cancel());waiting.show();
        io.execute(()->{try{List<OnlineSchemaCatalog.Item> presets;PlumRecipes.Catalog official;try(InputStream in=getAssets().open("online-schemas.json")){presets=OnlineSchemaCatalog.read(in);}try(InputStream in=getAssets().open("plum-catalog.toml")){official=PlumRecipes.catalog(readCatalogText(in),"rime/plum");}
            GitHubSchemaSearch.Inspection result=new GitHubSchemaSearch(cache).inspect(repository,presets,official,cancel);runOnUiThread(()->{if(!isFinishing())waiting.dismiss();if(destroyed||cancel.isCancelled()||!githubMode)return;String message=repository.fullName+"\n★ "+repository.stars+"\n\n"+repository.description+"\n\n"+result.note;AlertDialog.Builder builder=dialog().setTitle(repository.name).setMessage(message).setNegativeButton("关闭",null).setNeutralButton("项目主页",(d,w)->openRepository(repository.fullName));if(!result.options.isEmpty())builder.setPositiveButton("选择安装方式",(d,w)->{String[] labels=new String[result.options.size()];for(int i=0;i<labels.length;i++)labels[i]=result.options.get(i).label;dialog().setTitle("选择安装方式").setItems(labels,(a,index)->details(result.options.get(index).item)).setNegativeButton("取消",null).show();});builder.show();});
        }catch(Exception e){runOnUiThread(()->{if(!isFinishing())waiting.dismiss();if(!destroyed&&!cancel.isCancelled())error(e);});}});
    }
    private void openRepository(String repository){try{startActivity(new Intent(Intent.ACTION_VIEW,Uri.parse("https://github.com/"+repository)));}catch(ActivityNotFoundException ignored){}}
    private String readCatalogText(InputStream input)throws IOException{ByteArrayOutputStream out=new ByteArrayOutputStream();ResourceArchive.copy(input,out,512*1024,null);return new String(out.toByteArray(),java.nio.charset.StandardCharsets.UTF_8);}
    private void catalogSource(){
        EditText address=addressInput("HTTPS JSON / TOML 目录地址，留空使用内置目录");address.setText(getSharedPreferences("online-schemas",0).getString("catalog",""));
        AlertDialog d=dialog().setTitle("设置预置方案目录源").setView(address).setNegativeButton("取消",null).setPositiveButton("保存",null).create();d.setOnShowListener(x->d.getButton(-1).setOnClickListener(v->{String url=address.getText().toString().trim();if(!url.isEmpty()&&!url.startsWith("https://")){address.setError("目录地址需要使用 HTTPS");return;}getSharedPreferences("online-schemas",0).edit().putString("catalog",url).apply();d.dismiss();if(plumMode){Toast.makeText(this,"已保存，切换到预置方案目录即可查看",Toast.LENGTH_LONG).show();}else loadCatalog();}));d.show();
    }
    private void customPlum(){
        LinearLayout form=column();form.setPadding(ui.dp(20),0,ui.dp(20),0);EditText address=addressInput("luna-pinyin、:preset 或 仓库:配方");form.addView(address);
        TextView help=ui.text("支持 @分支、名称=值 参数和多个配方组合。\n例如：iDvel/rime-ice:others/recipes/full\n或 luna-pinyin emoji emoji:customize schema=luna_pinyin",12,ui.muted,false);help.setPadding(0,ui.dp(12),0,0);form.addView(help);
        AlertDialog d=dialog().setTitle("导入东风破配方").setView(form).setNegativeButton("取消",null).setPositiveButton("查看",null).create();d.setOnShowListener(x->d.getButton(-1).setOnClickListener(v->{try{PlumRecipes.Catalog source=plumCatalog;if(source==null)try(InputStream in=getAssets().open("plum-catalog.toml")){source=PlumRecipes.catalog(readCatalogText(in),"rime/plum");}OnlineSchemaCatalog.Item item=PlumRecipes.item(address.getText().toString(),"",source);d.dismiss();details(item);}catch(IOException e){address.setError(e.getMessage());}}));d.show();
    }
    private void customRepository(){
        LinearLayout form=column();form.setPadding(ui.dp(20),0,ui.dp(20),0);EditText address=addressInput("GitHub 地址或 owner/repo"),ref=addressInput("分支、标签或提交版本；留空使用默认分支");form.addView(address);form.addView(ref);
        AlertDialog d=dialog().setTitle("添加 GitHub 仓库").setView(form).setNegativeButton("取消",null).setPositiveButton("查看",null).create();d.setOnShowListener(x->d.getButton(-1).setOnClickListener(v->{try{OnlineSchemaCatalog.Item item=OnlineSchemaCatalog.custom(address.getText().toString(),ref.getText().toString());d.dismiss();details(item);}catch(IOException e){address.setError(e.getMessage());}}));d.show();
    }
    private void details(OnlineSchemaCatalog.Item item){
        StringBuilder description=new StringBuilder(item.description).append("\n\n作者：").append(item.author).append("\n分类：").append(item.category);
        if(!item.requirements.isEmpty())description.append("\n").append(item.requirements);
        if(item.plum!=null)description.append("\n\n配方：").append(item.plum.description()).append("\n依赖将在下载时自动解析。");else{description.append("\n\n包含来源：");for(OnlineSchemaCatalog.Source source:item.sources){description.append("\n").append(source.repo);if(!source.release.isEmpty())description.append("\n  ").append(source.asset).append("（").append(source.release.equals("latest")?"最新正式版":source.release).append("）");}}
        description.append("\n\n下载后可选择启用方案，默认导入独立方案组。");
        AlertDialog.Builder builder=dialog().setTitle(item.name).setMessage(description).setNegativeButton("关闭",null).setNeutralButton("项目主页",(d,w)->{try{startActivity(new Intent(Intent.ACTION_VIEW,Uri.parse(item.repositoryUrl())));}catch(ActivityNotFoundException ignored){}});
        List<String> groups=installed.get(item.id);
        builder.setPositiveButton(groups==null?"下载":"管理已安装",(d,w)->{if(groups==null)download(item);else dialog().setTitle(item.name).setItems(new String[]{"启用并部署","重新下载到新方案组","删除已安装方案组"},(a,index)->{if(index==1)download(item);else if(index==2)chooseRemoval(groups);else chooseActivation(groups);}).setNegativeButton("取消",null).show();});builder.show();
    }
    private void download(OnlineSchemaCatalog.Item item){
        if(packing){Toast.makeText(this,"正在准备导入，请稍候",Toast.LENGTH_SHORT).show();return;}
        OnlineSchemaDownloads.Job job=OnlineSchemaDownloads.current();if(job!=null&&job.state==OnlineSchemaDownloads.State.DOWNLOADING){Toast.makeText(this,"请先完成或取消当前下载",Toast.LENGTH_SHORT).show();return;}
        if(OnlineSchemaDownloads.start(item,cache)==null)Toast.makeText(this,"正在清理缓存或导入方案，请稍后重试",Toast.LENGTH_SHORT).show();else pendingCachedImport=false;updateTask();
    }
    private void updateTask(){
        OnlineSchemaDownloads.Job job=OnlineSchemaDownloads.current();OnlineSchemaDownloads.State state=job==null?null:job.state;if(downloadsMode()&&(job!=observedDownload||state!=observedDownloadState))refreshDownloads();observedDownload=job;observedDownloadState=state;
        updateDownloadsControls();
        if(job==null){pendingCachedImport=false;task.setVisibility(View.GONE);return;}task.setVisibility(View.VISIBLE);taskTitle.setText(job.item.name);
        taskStatus.setText(OnlineSchemaActivation.running?OnlineSchemaActivation.message:job.message+(job.bytes>0?"\n"+android.text.format.Formatter.formatFileSize(this,job.bytes)+(job.total>0?" / "+android.text.format.Formatter.formatFileSize(this,job.total):""):""));
        boolean active=job.state==OnlineSchemaDownloads.State.DOWNLOADING;progress.setVisibility(active?View.VISIBLE:View.GONE);progress.setIndeterminate(job.total<=0);if(job.total>0){progress.setMax(1000);progress.setProgress((int)Math.min(1000,job.bytes*1000/job.total));}
        taskAction.setText(packing?"正在准备…":active?(job.cachedEntry==null?"取消下载":"取消准备"):job.state==OnlineSchemaDownloads.State.READY?"选择方案并导入":"重试");taskAction.setEnabled(!packing);
        if(pendingCachedImport&&!active){pendingCachedImport=false;if(job.state==OnlineSchemaDownloads.State.READY)chooseSchemas(job);else if(job.state==OnlineSchemaDownloads.State.FAILED)error(new IOException(job.message));}
    }
    private void taskAction(){OnlineSchemaDownloads.Job job=OnlineSchemaDownloads.current();if(job==null||packing)return;if(job.state==OnlineSchemaDownloads.State.DOWNLOADING)job.cancel();else if(job.state==OnlineSchemaDownloads.State.READY)chooseSchemas(job);else if(job.cachedEntry!=null)reimportDownload(job.cachedEntry);else download(job.item);}
    private void chooseSchemas(OnlineSchemaDownloads.Job job){
        if(job.prepared==null)return;List<OnlineSchemaRepository.Schema> schemas=job.prepared.schemas;String[] labels=new String[schemas.size()];boolean[] checked=new boolean[schemas.size()];List<String> selected=new ArrayList<>();
        for(int i=0;i<labels.length;i++){OnlineSchemaRepository.Schema schema=schemas.get(i);labels[i]=schema.name+"\n"+schema.id;checked[i]=job.prepared.defaults.contains(schema.id);if(checked[i])selected.add(schema.id);}if(selected.isEmpty()){checked[0]=true;selected.add(schemas.get(0).id);}
        AlertDialog d=dialog().setTitle("选择要启用的输入方案").setMultiChoiceItems(labels,checked,(a,index,on)->{String id=schemas.get(index).id;if(on)selected.add(id);else selected.remove(id);}).setNegativeButton("取消",null).setPositiveButton("继续导入",null).create();
        d.setOnShowListener(a->d.getButton(-1).setOnClickListener(v->{if(selected.isEmpty()){Toast.makeText(this,"请至少选择一个方案",Toast.LENGTH_SHORT).show();return;}if(!OnlineSchemaDownloads.pin(job)){Toast.makeText(this,"下载内容已变化，请重新下载",Toast.LENGTH_SHORT).show();return;}importPinned=true;d.dismiss();packing=true;updateTask();List<String> ids=new ArrayList<>(selected);io.execute(()->{
            try{File archive=job.prepared.packageSelection(ids,cache);runOnUiThread(()->{packing=false;if(destroyed){releaseImport();return;}try{startActivityForResult(new Intent(this,ResourceShareActivity.class).putExtra(ResourceShareActivity.EXTRA_MODE,ResourceShareActivity.MODE_IMPORT).putExtra(ResourceShareActivity.EXTRA_DYNAMIC_COLOR,getIntent().getBooleanExtra(ResourceShareActivity.EXTRA_DYNAMIC_COLOR,false)).putExtra(ResourceShareActivity.EXTRA_ONLINE_ARCHIVE,archive.getAbsolutePath()),200);}catch(Exception e){releaseImport();error(e);}});}
            catch(Exception e){runOnUiThread(()->{packing=false;releaseImport();if(!destroyed){updateTask();error(e);}});}
        });}));d.show();
    }
    private void readInstalled(){
        io.execute(()->{Map<String,List<String>> result=new HashMap<>();Set<String> repositories=new HashSet<>();File[] groups=new File(Config.getDataDir(),"schemas").listFiles(File::isDirectory);if(groups!=null)for(File group:groups){File marker=new File(group,"online-source.properties");if(!marker.isFile()||marker.length()>65536)continue;try(InputStream in=new FileInputStream(marker)){Properties p=new Properties();p.load(in);String id=p.getProperty("catalog.id");if(id!=null)result.computeIfAbsent(id,key->new ArrayList<>()).add(group.getName());String repository=p.getProperty("catalog.repository","");if(repository.startsWith("https://github.com/"))repositories.add(repository.substring("https://github.com/".length()).toLowerCase(Locale.ROOT));}catch(Exception ignored){}}
            runOnUiThread(()->{if(destroyed)return;installed.clear();installed.putAll(result);installedRepositories.clear();installedRepositories.addAll(repositories);applyFilter();});
        });
    }
    private void chooseActivation(List<String> groups){if(groups.size()==1)activate(groups.get(0));else dialog().setTitle("选择方案组").setItems(groups.toArray(new String[0]),(d,index)->activate(groups.get(index))).setNegativeButton("取消",null).show();}
    private void activate(String group){
        try{ResourceArchive.resourceDirectory(new File(Config.getDataDir(),"schemas"),group);}catch(IOException e){error(e);readInstalled();return;}
        if(!OnlineSchemaActivation.start(group)){Toast.makeText(this,OnlineSchemaActivation.message,Toast.LENGTH_LONG).show();return;}
        main.postDelayed(new Runnable(){public void run(){if(destroyed)return;if(OnlineSchemaActivation.running){main.postDelayed(this,500);return;}dialog().setTitle("方案部署").setMessage(OnlineSchemaActivation.message).setPositiveButton("确定",null).show();}},500);
    }
    private void releaseImport(){if(importPinned){importPinned=false;OnlineSchemaDownloads.unpin();}}
    @Override protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (request == 200) releaseImport();
        if (request != 200 || result != RESULT_OK || data == null) return;
        String group = data.getStringExtra("installed_group");
        if (group == null) return;
        readInstalled();
        boolean requested = data.getBooleanExtra(ResourceShareActivity.EXTRA_DEPLOY_REQUESTED, false);
        boolean started = data.getBooleanExtra(ResourceShareActivity.EXTRA_DEPLOY_STARTED, false);
        String configError = data.getStringExtra(ResourceShareActivity.EXTRA_DEPLOY_CONFIG_ERROR);
        if (!requested) {
            dialog().setTitle("方案已安装").setMessage("方案组：" + group)
                    .setNegativeButton("稍后启用", null)
                    .setPositiveButton("启用并部署", (d, w) -> activate(group)).show();
        } else if (configError != null && !configError.isEmpty()) {
            dialog().setTitle("方案已导入")
                    .setMessage("方案组：" + group + "\n方案已导入，但启用列表保存失败：" + configError
                            + "\n请在该方案组中检查 default.custom.yaml 后再部署。")
                    .setPositiveButton("完成", null).show();
        } else if (!started) {
            dialog().setTitle("方案已导入")
                    .setMessage("方案组：" + group + "\n引擎忙或尚未就绪，后台部署未能启动。")
                    .setNegativeButton("稍后", null)
                    .setPositiveButton("重试部署", (d, w) -> retryBackgroundDeployment(group)).show();
        }
    }

    private void retryBackgroundDeployment(String group) {
        File root = new File(Config.getDataDir(), "schemas");
        TrimeService service = TrimeService.getInstance();
        Rime rime = service == null ? null : service.getRime();
        boolean started = rime != null && rime.requestImportDeploy(new File(root, group), null);
        if (started) {
            Toast.makeText(this, "后台部署已启动，可在通知栏查看进度", Toast.LENGTH_LONG).show();
        } else {
            Toast.makeText(this, "请先启用输入法，待引擎就绪或维护结束后重试", Toast.LENGTH_LONG).show();
        }
    }
    private void chooseRemoval(List<String> groups){if(groups.size()==1)confirmRemoval(groups.get(0));else dialog().setTitle("选择要删除的方案组").setItems(groups.toArray(new String[0]),(d,index)->confirmRemoval(groups.get(index))).setNegativeButton("取消",null).show();}
    private void confirmRemoval(String group){
        dialog().setTitle("删除方案组："+group).setMessage("将整个方案组及其中的用户词库移至可恢复备份，可在资源管理的「已删除资源」恢复。当前使用的方案组需要先切换后才能删除。")
            .setNegativeButton("取消",null).setPositiveButton("移至备份",(d,w)->io.execute(()->{try{
                ResourceCatalog.Item item=null;for(ResourceCatalog.Item candidate:ResourceCatalog.list(ResourceArchive.Type.GROUP,new File(Config.getDataDir(),"schemas"),null))if(candidate.name.equals(group)){item=candidate;break;}
                if(item==null)throw new IOException("方案组已不存在");com.osfans.trime.TrimeService service=com.osfans.trime.TrimeService.getInstance();if(service!=null&&service.getRime()!=null&&service.getRime().isSyncingUserData())throw new IOException("正在同步用户词库，请完成后再删除方案组");ResourceCatalog.remove(item,Config.getTheme(),Config.getGroup(),new ImportHistory(new File(getFilesDir(),"resource-import-history")));
                runOnUiThread(()->{if(!destroyed){readInstalled();Toast.makeText(this,"方案组已移至备份",Toast.LENGTH_LONG).show();}});
            }catch(Exception e){runOnUiThread(()->error(e));}})).show();
    }
    private boolean downloadsMode(){return "已下载".equals(filter);}
    private void updateCategorySelection(){for(int i=0;i<categoryButtons.getChildCount();i++){View button=categoryButtons.getChildAt(i);button.setBackground(ui.shape(filter.equals(button.getTag())?ui.soft:0,10,0));}}
    private void selectFilter(String category){
        boolean wasDownloads=downloadsMode(),nextDownloads="已下载".equals(category);
        if(wasDownloads&&!nextDownloads)downloadsQuery=search.getText().toString();
        else if(!wasDownloads&&nextDownloads){if(githubMode)githubDraft=search.getText().toString();else libraryQuery=search.getText().toString();}
        filter=category;updateCategorySelection();
        if(wasDownloads!=nextDownloads)search.setText(nextDownloads?downloadsQuery:githubMode?githubDraft:libraryQuery);
        updateDirectory();applyFilter();if(nextDownloads)refreshDownloads();
    }
    private void showDownloads(){selectFilter("已下载");}
    private void refreshDownloads(){
        int generation=++downloadsGeneration;downloadsLoading=true;if(downloadsMode())applyDownloadsFilter();
        io.execute(()->{try{List<OnlineSchemaCache.Entry> entries=OnlineSchemaCache.list(cache);runOnUiThread(()->{if(destroyed||generation!=downloadsGeneration)return;downloadsLoading=false;downloads.clear();downloads.addAll(entries);if(downloadsMode())applyDownloadsFilter();});}
            catch(Exception e){runOnUiThread(()->{if(destroyed||generation!=downloadsGeneration)return;downloadsLoading=false;if(downloadsMode()){applyDownloadsFilter();error(e);}});}});
    }
    private void applyDownloadsFilter(){
        String query=search.getText().toString().trim().toLowerCase(Locale.ROOT);long bytes=0;downloadsAdapter.setNotifyOnChange(false);downloadsAdapter.clear();
        for(OnlineSchemaCache.Entry entry:downloads){bytes+=entry.bytes;if(query.isEmpty()||(entry.label+" "+entry.path).toLowerCase(Locale.ROOT).contains(query))downloadsAdapter.add(entry);}
        downloadsAdapter.notifyDataSetChanged();empty.setText(downloadsLoading?"正在读取下载缓存…":downloads.isEmpty()?"暂无下载缓存":downloadsAdapter.isEmpty()?"没有匹配的下载文件":"已下载（"+downloads.size()+" 项） · "+android.text.format.Formatter.formatFileSize(this,bytes));
        updateDownloadsControls();
    }
    private void updateDownloadsControls(){
        OnlineSchemaDownloads.Job job=OnlineSchemaDownloads.current();boolean blocked=packing||loading||githubBusy||job!=null&&job.state==OnlineSchemaDownloads.State.DOWNLOADING;
        String reason=packing?"正在准备导入，暂不能清理。":job!=null&&job.state==OnlineSchemaDownloads.State.DOWNLOADING?"下载任务进行中，完成或取消后可清理。":githubBusy?"GitHub 搜索进行中，结束后可清理。":loading?"目录加载中，完成后可清理。":"";
        downloadsInfo.setText("缓存目录："+cache.getAbsolutePath()+"\n清理缓存不会删除已安装方案及用户词库。"+(reason.isEmpty()?"":"\n"+reason));downloadsClear.setEnabled(!downloadsLoading&&!downloads.isEmpty()&&!blocked);
    }
    private boolean canCleanDownloads(){if(packing||githubBusy||loading){Toast.makeText(this,"请先完成或取消当前操作",Toast.LENGTH_SHORT).show();return false;}return true;}
    private void downloadActions(OnlineSchemaCache.Entry entry){
        AlertDialog.Builder builder=dialog().setTitle(entry.label).setMessage(entry.path+"\n\n"+(OnlineSchemaLocal.canImport(entry)?"可从本地缓存重新选择方案并导入；原文件会保留。":"此项是辅助缓存，不能独立导入。可删除以释放空间。"))
            .setNegativeButton("取消",null).setNeutralButton("删除缓存",(d,w)->confirmDeleteDownload(entry));
        if(OnlineSchemaLocal.canImport(entry))builder.setPositiveButton("重新导入",(d,w)->reimportDownload(entry));builder.show();
    }
    private void reimportDownload(OnlineSchemaCache.Entry entry){
        if(!canCleanDownloads())return;
        try{OnlineSchemaDownloads.Job job=OnlineSchemaDownloads.reopen(entry,cache);if(job==null){Toast.makeText(this,"请先完成当前下载或导入操作",Toast.LENGTH_SHORT).show();return;}pendingCachedImport=true;updateTask();}
        catch(IOException e){error(e);refreshDownloads();}
    }
    private void confirmDeleteDownload(OnlineSchemaCache.Entry entry){if(!canCleanDownloads())return;dialog().setTitle("删除下载缓存？").setMessage(entry.label+" · "+android.text.format.Formatter.formatFileSize(this,entry.bytes)+"\n"+entry.path+"\n\n删除后需要时重新下载；已安装方案不受影响。").setNegativeButton("取消",null).setPositiveButton("删除",(a,b)->cleanDownloads(entry)).show();}
    private void confirmClearDownloads(){if(!canCleanDownloads())return;dialog().setTitle("清理全部下载缓存？").setMessage("清理下载包、模型缓存、临时解压文件和搜索缓存。已安装方案及用户词库保留。").setNegativeButton("取消",null).setPositiveButton("清理",(a,b)->cleanDownloads(null)).show();}
    private void cleanDownloads(OnlineSchemaCache.Entry entry){if(!canCleanDownloads())return;io.execute(()->{try{long bytes=OnlineSchemaDownloads.clean(cache,entry);runOnUiThread(()->{if(!destroyed){updateTask();Toast.makeText(this,"已清理 "+android.text.format.Formatter.formatFileSize(this,bytes),Toast.LENGTH_LONG).show();refreshDownloads();}});}catch(Exception e){runOnUiThread(()->error(e));}});}
}
