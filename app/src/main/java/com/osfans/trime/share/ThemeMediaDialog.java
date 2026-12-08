package com.osfans.trime.share;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;
import android.media.MediaMetadataRetriever;
import android.media.MediaPlayer;
import android.net.Uri;
import android.provider.OpenableColumns;
import android.view.ViewGroup;
import android.view.View;
import android.view.LayoutInflater;
import android.webkit.MimeTypeMap;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;
import android.widget.BaseAdapter;
import android.widget.CheckedTextView;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.util.concurrent.Callable;

import com.osfans.trime.share.ThemeMediaFiles.Entry;
import com.osfans.trime.share.ThemeMediaFiles.Kind;
import com.osfans.trime.share.ThemeMediaFiles.Scope;
import com.osfans.trime.theme.SvgBackgroundDrawable;

/** 资源管理与样式属性编辑共用的媒体选择器，复用调用方的工作线程。 */
public final class ThemeMediaDialog {
    public static final int REQUEST_MEDIA = 230;
    public interface Callback<T> { void accept(T value); }
    public interface Tasks {
        <T> void run(String message, Callable<T> work, Callback<T> result);
    }
    private final Activity activity;
    private final Tasks tasks;
    private Pending pending;
    private MediaPlayer player;
    private long playbackGeneration;

    private static final class Pending {
        final Scope scope;
        final Kind kind;
        final boolean local;
        final Callback<String> selection;
        Pending(Scope scope, Kind kind, boolean local, Callback<String> selection) {
            this.scope = scope; this.kind = kind; this.local = local; this.selection = selection;
        }
    }

    public ThemeMediaDialog(Activity activity, Tasks tasks) {
        this.activity = activity;
        this.tasks = tasks;
    }

    /** Icons are selected in one dialog; null means the function's default icon. */
    public void showIcons(Scope scope,String current,String defaultImage,String defaultLabel,Callback<String> selection){
        tasks.run("正在查找主题图标…",()->{
            java.util.List<Entry> entries=new java.util.ArrayList<>();
            for(Entry entry:ThemeMediaFiles.list(scope,Kind.IMAGE,false))
                if(entry.reference.toLowerCase(java.util.Locale.ROOT).endsWith(".png"))entries.add(entry);
            return entries;
        },entries->{
            int checked=current==null||current.isEmpty()?0:-1;
            for(int i=0;i<entries.size();i++){
                Entry entry=entries.get(i);
                if(current!=null&&(current.equals(entry.reference)||(current+".png").equals(entry.reference)))checked=i+1;
            }
            IconAdapter icons=new IconAdapter(entries,scope,defaultImage,defaultLabel);
            AlertDialog dialog=new AlertDialog.Builder(activity).setTitle("选择主题图标 · "+scope.theme+(scope.style==null?"":" / "+scope.style))
                    .setSingleChoiceItems(icons,checked,(d,index)->{d.dismiss();selection.accept(index==0?null:entries.get(index-1).reference);})
                    .setNegativeButton("取消",null).create();
            dialog.setOnDismissListener(d->icons.close());
            dialog.show();
        });
    }

    /** Decode only visible icons off the UI thread; close the loader with its dialog. */
    private final class IconAdapter extends BaseAdapter {
        final java.util.List<Entry> entries;
        final Scope scope;
        final String defaultImage,defaultLabel,initial;
        final android.util.LruCache<Integer,Bitmap> images=new android.util.LruCache<Integer,Bitmap>(4*1024*1024){
            @Override protected int sizeOf(Integer key,Bitmap image){return image.getByteCount();}
        };
        final java.util.Set<Integer> loading=new java.util.HashSet<>(),failed=new java.util.HashSet<>();
        final java.util.concurrent.ExecutorService loader=java.util.concurrent.Executors.newSingleThreadExecutor();
        final int size=Math.min(dp(44),256);
        volatile boolean closed;
        IconAdapter(java.util.List<Entry> entries,Scope scope,String defaultImage,String label){
            this.entries=entries;this.scope=scope;this.defaultImage=defaultImage;
            defaultLabel=label==null||label.trim().isEmpty()?"按钮":label.trim();
            initial=defaultLabel.substring(0,defaultLabel.offsetByCodePoints(0,1));
        }
        @Override public int getCount(){return entries.size()+1;}
        @Override public Object getItem(int position){return position==0?null:entries.get(position-1);}
        @Override public long getItemId(int position){return position;}
        @Override public View getView(int position,View recycled,ViewGroup parent){
            CheckedTextView row=recycled instanceof CheckedTextView?(CheckedTextView)recycled:
                    (CheckedTextView)LayoutInflater.from(activity).inflate(android.R.layout.simple_list_item_single_choice,parent,false);
            row.setText(position==0?"默认":entries.get(position-1).label());
            row.setContentDescription(position==0?"默认图标预览："+defaultLabel:null);
            row.setTextSize(15);row.setMinHeight(dp(72));row.setMaxLines(2);row.setEllipsize(android.text.TextUtils.TruncateAt.END);
            row.setPadding(dp(20),dp(8),dp(20),dp(8));row.setCompoundDrawablePadding(dp(12));
            Bitmap image=images.get(position);
            IconThumbnail preview=new IconThumbnail(image,position==0?initial:failed.contains(position)?"?":"…");
            preview.setBounds(0,0,dp(44),dp(44));row.setCompoundDrawables(preview,null,null,null);
            if(image==null&&!closed&&!failed.contains(position)&&loading.add(position)){
                loader.execute(()->{
                    Bitmap decoded=null;
                    try{
                        File file=position==0?defaultIconFile():entries.get(position-1).file;
                        if(file!=null&&!Thread.currentThread().isInterrupted())decoded=thumbnail(file,size);
                    }
                    catch(IOException|RuntimeException ignored){}
                    final Bitmap bitmap=decoded;
                    activity.runOnUiThread(()->{
                        loading.remove(position);
                        if(closed){if(bitmap!=null)bitmap.recycle();return;}
                        if(bitmap==null)failed.add(position);else images.put(position,bitmap);
                        notifyDataSetChanged();
                    });
                });
            }
            return row;
        }
        private File defaultIconFile()throws IOException{
            if(defaultImage==null||defaultImage.isEmpty())return null;
            String reference=defaultImage.endsWith(".png")?defaultImage:defaultImage+".png";
            File file=ThemeMediaFiles.resolve(scope,Kind.IMAGE,reference);
            if(file==null){
                File shared=ResourceArchive.child(new File(scope.root.getParentFile(),"images"),reference);
                if(shared.isFile())file=shared;
            }
            return file;
        }
        void close(){closed=true;loader.shutdownNow();images.evictAll();}
    }

    /** A neutral checkerboard keeps both light and dark transparent PNGs visible. */
    private static final class IconThumbnail extends Drawable {
        final Bitmap image;final String fallback;
        final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG|Paint.FILTER_BITMAP_FLAG);
        IconThumbnail(Bitmap image,String fallback){this.image=image;this.fallback=fallback;}
        @Override public void draw(Canvas canvas){
            RectF box=new RectF(getBounds());float tile=box.width()/4;
            int saved=canvas.save();
            android.graphics.Path clip=new android.graphics.Path();clip.addRoundRect(box,tile/2,tile/2,android.graphics.Path.Direction.CW);canvas.clipPath(clip);
            for(int y=0;y<4;y++)for(int x=0;x<4;x++){
                paint.setColor((x+y)%2==0?0xffc4cbd5:0xffe0e5ec);
                canvas.drawRect(box.left+x*tile,box.top+y*tile,box.left+(x+1)*tile,box.top+(y+1)*tile,paint);
            }
            if(image!=null){
                float inset=box.width()/10;RectF target=new RectF(box);target.inset(inset,inset);
                float scale=Math.min(target.width()/image.getWidth(),target.height()/image.getHeight());
                float width=image.getWidth()*scale,height=image.getHeight()*scale;
                paint.setColor(0xffffffff);
                canvas.drawBitmap(image,null,new RectF(box.centerX()-width/2,box.centerY()-height/2,box.centerX()+width/2,box.centerY()+height/2),paint);
            }else{
                paint.setColor(0xff48566b);paint.setTextSize(box.height()*.48f);paint.setTextAlign(Paint.Align.CENTER);
                canvas.drawText(fallback,box.centerX(),box.centerY()-(paint.ascent()+paint.descent())/2,paint);
            }
            canvas.restoreToCount(saved);
        }
        @Override public void setAlpha(int alpha){paint.setAlpha(alpha);invalidateSelf();}
        @Override public void setColorFilter(ColorFilter filter){paint.setColorFilter(filter);invalidateSelf();}
        @Override public int getOpacity(){return PixelFormat.TRANSLUCENT;}
    }

    private int dp(int value){return Math.round(value*activity.getResources().getDisplayMetrics().density);}

    /** selection 为空表示管理模式，否则将实际可解析的相对路径交回属性输入框。 */
    public void show(Scope scope, Kind kind, Callback<String> selection) {
        boolean manage = selection == null;
        tasks.run("正在查找" + kind.label + "…", () -> ThemeMediaFiles.list(scope, kind, manage), entries -> {
            String[] labels = new String[entries.size()];
            for (int i = 0; i < labels.length; i++) labels[i] = entries.get(i).label();
            AlertDialog.Builder builder = new AlertDialog.Builder(activity)
                    .setTitle((manage ? kind.label + "管理" : "选择" + kind.label) + " · " + scope.theme
                            + (scope.style == null ? "" : " / " + scope.style))
                    .setNegativeButton("关闭", null)
                    .setPositiveButton("从系统添加", (d, w) -> chooseImport(scope, kind, selection));
            if (entries.isEmpty()) builder.setMessage("暂无可用文件，可从系统文件选择器添加。");
            else builder.setItems(labels, (d, i) -> showEntry(scope, kind, entries.get(i), selection));
            if (manage) builder.setNeutralButton("已删除文件", (d, w) -> showBackups(scope, kind));
            builder.show();
        });
    }

    private void showEntry(Scope scope, Kind kind, Entry entry, Callback<String> selection) {
        tasks.run("正在读取媒体信息…", () -> kind == Kind.IMAGE ? thumbnail(entry.file) : null, bitmap -> {
            LinearLayout content = new LinearLayout(activity);
            content.setOrientation(LinearLayout.VERTICAL);
            int padding = (int) (16 * activity.getResources().getDisplayMetrics().density);
            content.setPadding(padding, padding, padding, padding);
            TextView info = new TextView(activity);
            info.setText(entry.label() + "\n" + android.text.format.Formatter.formatFileSize(activity, entry.size));
            content.addView(info);
            if (bitmap != null) {
                ImageView image = new ImageView(activity);
                image.setImageBitmap(bitmap);
                image.setAdjustViewBounds(true);
                image.setScaleType(ImageView.ScaleType.FIT_CENTER);
                image.setMaxHeight(padding * 16);
                content.addView(image, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            } else if (kind == Kind.IMAGE) {
                TextView unsupported = new TextView(activity);
                unsupported.setText("无法生成缩略图"); content.addView(unsupported);
            }
            if (kind == Kind.SOUND) {
                android.widget.Button play = new android.widget.Button(activity);
                play.setAllCaps(false);
                play.setText("试听音效");
                play.setOnClickListener(v -> play(entry.file));
                content.addView(play);
            }
            AlertDialog.Builder builder = new AlertDialog.Builder(activity).setTitle(kind.label + "详情")
                    .setView(content).setNegativeButton("返回列表", (d, w) -> show(scope, kind, selection));
            if (selection != null) {
                builder.setPositiveButton("使用此文件", (d, w) -> selection.accept(entry.reference));
            } else if (entry.local == (scope.style != null)) {
                builder.setPositiveButton("删除", (d, w) -> confirmRemove(scope, kind, entry));
            } else {
                TextView notice = new TextView(activity);
                notice.setText("主题共用文件请在主题管理中删除。" ); content.addView(notice);
            }
            AlertDialog dialog = builder.create();
            dialog.setOnDismissListener(d -> stopPlayback());
            dialog.show();
        });
    }

    private void chooseImport(Scope scope, Kind kind, Callback<String> selection) {
        if (selection != null && scope.style != null) {
            new AlertDialog.Builder(activity).setTitle("选择保存位置")
                    .setItems(new String[]{"当前配色（仅此配色使用）", "所属主题（供其他配色使用）"},
                            (d, i) -> launchPicker(scope, kind, i == 0, selection))
                    .setNegativeButton("取消", null).show();
        } else launchPicker(scope, kind, scope.style != null, selection);
    }

    private void launchPicker(Scope scope, Kind kind, boolean local, Callback<String> selection) {
        pending = new Pending(scope, kind, local, selection);
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT).setType(kind.mime);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        if (kind == Kind.SOUND) {
            intent.setType("*/*");
            intent.putExtra(Intent.EXTRA_MIME_TYPES, new String[]{"audio/*", "application/ogg"});
        }
        try { activity.startActivityForResult(intent, REQUEST_MEDIA); }
        catch (Exception e) { pending = null; notifyUser("无法打开系统文件选择器"); }
    }

    public boolean onActivityResult(int requestCode, int resultCode, Intent data) {
        if (requestCode != REQUEST_MEDIA) return false;
        Pending request = pending;
        pending = null;
        if (resultCode != Activity.RESULT_OK || data == null || data.getData() == null) return true;
        // Activity 已重建时不猜测旧的目标目录，避免将资源导入错误主题。
        if (request == null) { notifyUser("选择目标已失效，请重新添加文件"); return true; }
        Uri uri = data.getData();
        tasks.run("正在添加并校验" + request.kind.label + "…", () -> {
            String name = displayName(uri, request.kind);
            try (InputStream input = activity.getContentResolver().openInputStream(uri)) {
                if (input == null) throw new IOException("无法读取所选文件");
                return ThemeMediaFiles.add(request.scope, request.kind, request.local, name, input,
                        file -> validate(file, request.kind));
            }
        }, entry -> {
            notifyUser("已添加：" + entry.reference);
            if (request.selection != null) request.selection.accept(entry.reference);
            else show(request.scope, request.kind, null);
        });
        return true;
    }

    private String displayName(Uri uri, Kind kind) throws IOException {
        String name = null;
        try (Cursor cursor = activity.getContentResolver().query(uri, new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null)) {
            if (cursor != null && cursor.moveToFirst()) name = cursor.getString(0);
        }
        if (name == null || name.isEmpty()) name = "media";
        // 提供者名称不可信：不使用路径部分，不接受控制字符及路径分隔符。
        name = name.replaceAll("[\\\\/:*?\"<>|\\p{Cntrl}]", "_").trim();
        if (name.startsWith(".") || name.startsWith("#")) name = "media" + name;
        if (!kind.accepts(name)) {
            String mime = activity.getContentResolver().getType(uri);
            String extension = mime == null ? null : MimeTypeMap.getSingleton().getExtensionFromMimeType(mime);
            if (extension != null && kind.accepts("media." + extension)) name = "media." + extension;
            else throw new IOException("无法识别所选文件格式");
        }
        if (name.length() > 110) name = "media" + name.substring(name.lastIndexOf('.'));
        return name;
    }

    private static Bitmap thumbnail(File file) throws IOException {
        return thumbnail(file,640);
    }

    private static Bitmap thumbnail(File file,int limit) throws IOException {
        if (SvgBackgroundDrawable.isSvg(file.getName()))
            return SvgBackgroundDrawable.load(file).thumbnail(limit);
        BitmapFactory.Options options = new BitmapFactory.Options();
        options.inJustDecodeBounds = true;
        BitmapFactory.decodeFile(file.getAbsolutePath(), options);
        if (options.outWidth <= 0 || options.outHeight <= 0) return null;
        options.inSampleSize = 1;
        while (Math.max(options.outWidth, options.outHeight) / options.inSampleSize > limit) options.inSampleSize *= 2;
        options.inJustDecodeBounds = false;
        return BitmapFactory.decodeFile(file.getAbsolutePath(), options);
    }

    private static void validate(File file, Kind kind) throws IOException {
        if (kind == Kind.IMAGE) {
            if (SvgBackgroundDrawable.isSvg(file.getName())) {
                Bitmap sample = SvgBackgroundDrawable.load(file).thumbnail(640);
                sample.recycle();
                return;
            }
            BitmapFactory.Options bounds = new BitmapFactory.Options();
            bounds.inJustDecodeBounds = true;
            BitmapFactory.decodeFile(file.getAbsolutePath(), bounds);
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0 || bounds.outWidth > 8192 || bounds.outHeight > 8192
                    || (long) bounds.outWidth * bounds.outHeight > 16000000L) throw new IOException("图片无效或尺寸过大");
            Bitmap sample = thumbnail(file);
            if (sample == null) throw new IOException("无法解码图片");
            sample.recycle();
        } else {
            MediaMetadataRetriever retriever = new MediaMetadataRetriever();
            try {
                retriever.setDataSource(file.getAbsolutePath());
                if (!"yes".equalsIgnoreCase(retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_AUDIO)))
                    throw new IOException("文件不包含可识别的音频");
            } catch (RuntimeException e) { throw new IOException("无法解析音效", e); }
            finally { retriever.release(); }
        }
    }

    public void previewSound(Scope scope, String reference, android.view.View anchor) {
        final long generation = ++playbackGeneration;
        tasks.run("正在查找音效…", () -> {
            File file = ThemeMediaFiles.resolve(scope, Kind.SOUND, reference);
            if (file == null) throw new IOException("找不到音效：" + reference);
            return file;
        }, file -> {
            if (generation == playbackGeneration && anchor.isAttachedToWindow()) play(file);
        });
    }

    private void play(File file) {
        stopPlayback();
        try {
            MediaPlayer next = new MediaPlayer();
            player = next;
            next.setDataSource(file.getAbsolutePath());
            next.setOnPreparedListener(p -> { if (player == p) p.start(); });
            next.setOnCompletionListener(p -> { if (player == p) stopPlayback(); });
            next.setOnErrorListener((p, what, extra) -> { if (player == p) stopPlayback(); notifyUser("无法播放音效"); return true; });
            next.prepareAsync();
        } catch (Exception e) { stopPlayback(); notifyUser("无法播放音效"); }
    }

    public void stopPlayback() {
        playbackGeneration++;
        if (player != null) { player.release(); player = null; }
    }

    private ImportHistory history() { return new ImportHistory(new File(activity.getFilesDir(), "resource-import-history")); }

    private void confirmRemove(Scope scope, Kind kind, Entry entry) {
        new AlertDialog.Builder(activity).setTitle("谨慎删除" + kind.label)
                .setMessage(entry.reference + "\n可能被配色或 Lua 脚本引用。建议先切换正在使用的主题或配色。删除后移至可恢复备份；不会自动改写引用。")
                .setNegativeButton("取消", (d, w) -> show(scope, kind, null))
                .setPositiveButton("移至备份", (d, w) -> tasks.run("正在备份…", () -> {
                    ThemeMediaFiles.remove(scope, kind, entry, history()); return true;
                }, ok -> show(scope, kind, null))).show();
    }

    private void showBackups(Scope scope, Kind kind) {
        tasks.run("正在读取已删除文件…", () -> ThemeMediaFiles.backups(scope, kind), backups -> {
            String[] names = new String[backups.size()];
            for (int i = 0; i < names.length; i++) names[i] = backups.get(i).reference;
            AlertDialog.Builder builder = new AlertDialog.Builder(activity).setTitle("已删除" + kind.label)
                    .setNegativeButton("返回", (d, w) -> show(scope, kind, null));
            if (names.length == 0) builder.setMessage("暂无备份");
            else builder.setItems(names, (d, i) -> new AlertDialog.Builder(activity).setTitle("媒体备份")
                    .setMessage(names[i] + "\n同名文件不会被覆盖。")
                    .setNegativeButton("取消", (a, b) -> showBackups(scope, kind))
                    .setNeutralButton("永久删除", (a, b) -> new AlertDialog.Builder(activity).setTitle("永久删除备份？")
                            .setMessage(names[i] + "\n此操作无法撤销。")
                            .setNegativeButton("取消", (x, y) -> showBackups(scope, kind))
                            .setPositiveButton("删除", (x, y) -> tasks.run("正在删除备份…", () -> {
                                ThemeMediaFiles.purge(scope, kind, backups.get(i)); return true;
                            }, ok -> showBackups(scope, kind))).show())
                    .setPositiveButton("恢复", (a, b) -> tasks.run("正在恢复…", () -> {
                        ThemeMediaFiles.restore(scope, kind, backups.get(i), history()); return true;
                    }, ok -> showBackups(scope, kind))).show());
            builder.show();
        });
    }

    private void notifyUser(String message) { Toast.makeText(activity, message, Toast.LENGTH_SHORT).show(); }
}
