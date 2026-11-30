package com.androlua;

import java.io.File;
import java.io.FileOutputStream;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.lang.Thread.UncaughtExceptionHandler;
import java.lang.reflect.Field;
import java.text.DateFormat;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Map;

import android.content.Context;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.PackageManager.NameNotFoundException;
import android.os.Build;
import android.os.Environment;
import android.util.Log;

import com.osfans.trime.Config;

import java.util.*;

/**
 * UncaughtException处理类,当程序发生Uncaught异常的时候,有该类来接管程序,并记录发送错误报告.
 * 
 * @author user
 * 
 */
public class CrashHandler implements UncaughtExceptionHandler
{

	public static final String TAG = "CrashHandler";
	private static final int MAX_REPORT_CHARS = 64 * 1024;
	private static final FatalExceptionHandler.Terminator TERMINATOR = new FatalExceptionHandler.Terminator()
	{
		@Override
		public void killProcess()
		{
			android.os.Process.killProcess(android.os.Process.myPid());
		}

		@Override
		public void exit(int status)
		{
			System.exit(status);
		}
	};

	//系统默认的UncaughtException处理类 
	private volatile Thread.UncaughtExceptionHandler mDefaultHandler;
	//CrashHandler实例
	private static CrashHandler INSTANCE = new CrashHandler();
	//程序的Context对象
	private Context mContext;
	//用来存储设备信息和异常信息
	private Map<String, String> infos = new LinkedHashMap<String, String>();

	//用于格式化日期,作为日志文件名的一部分
	private DateFormat formatter = new SimpleDateFormat("yyyy-MM-dd-HH-mm-ss");
	private final FatalExceptionHandler.Reporter reporter = this::handleException;

	/** 保证只有一个CrashHandler实例 */
	private CrashHandler()
	{
	}

	/** 获取CrashHandler实例 ,单例模式 */
	public static CrashHandler getInstance()
	{
		return INSTANCE;
	}

	/**
	 * 初始化
	 * 
	 * @param context
	 */
	public synchronized void init(Context context)
	{
		mContext = context;
		//获取系统默认的UncaughtException处理器
		UncaughtExceptionHandler current = Thread.getDefaultUncaughtExceptionHandler();
		if (current != this)
		{
			mDefaultHandler = current;
			//重复初始化时保留原处理器，避免把自己保存为委托。
			Thread.setDefaultUncaughtExceptionHandler(this);
		}
	}

	/**
	 * 当UncaughtException发生时会转入该函数来处理
	 */
	@Override
	public void uncaughtException(Thread thread, Throwable ex)
	{
		//保存日志成功与否都不能吞掉 fatal；系统处理器返回/抛错时仍须终止。
		FatalExceptionHandler.handle(thread, ex, this, mDefaultHandler, reporter, TERMINATOR);
	}

	/**
	 * 自定义错误处理,收集错误信息 发送错误报告等操作均在此完成.
	 * 
	 * @param ex
	 */
	private void handleException(Throwable ex)
	{
		if (ex == null)
		{
			return;
		}
		try
		{
			collectDeviceInfo(mContext);
		}
		catch (Throwable ignored)
		{
			//设备信息只是附加项，失败后仍尝试保存原异常。
		}
		//保存日志文件 
		saveCrashInfo2File(ex);
	}

	/**
	 * 收集设备参数信息
	 * @param ctx
	 */
	public void collectDeviceInfo(Context ctx)
	{
		try
		{
			PackageManager pm = ctx.getPackageManager();
			PackageInfo pi = pm.getPackageInfo(ctx.getPackageName(), PackageManager.GET_ACTIVITIES);
			if (pi != null)
			{
				String versionName = pi.versionName == null ? "null" : pi.versionName;
				String versionCode = pi.versionCode + "";
				infos.put("versionName", versionName);
				infos.put("versionCode", versionCode);
			}
		}
		catch (NameNotFoundException e)
		{
			Log.e(TAG, "an error occured when collect package info", e);
		}
		Field[] fields = Build.class.getDeclaredFields();
		for (Field field : fields)
		{
			try
			{
				field.setAccessible(true);
				Object obj=field.get(null);
				if(obj instanceof String[])
					infos.put(field.getName(), Arrays.toString((String[])obj));
				else
					infos.put(field.getName(), obj.toString());
				Log.d(TAG, field.getName() + " : " + field.get(null));
			}
			catch (Exception e)
			{
				Log.e(TAG, "an error occured when collect crash info", e);
			}
		}
		fields = Build.VERSION.class.getDeclaredFields();
		for (Field field : fields)
		{
			try
			{
				field.setAccessible(true);
				Object obj=field.get(null);
				if(obj instanceof String[])
					infos.put(field.getName(), Arrays.toString((String[])obj));
				else
					infos.put(field.getName(), obj.toString());
				Log.d(TAG, field.getName() + " : " + field.get(null));
			}
			catch (Exception e)
			{
				Log.e(TAG, "an error occured when collect crash info", e);
			}
		}
	}

	/**
	 * 保存错误信息到文件中
	 * 
	 * @param ex
	 * @return 返回文件名称,便于将文件传送到服务器
	 */
	private String saveCrashInfo2File(Throwable ex)
	{
		StringWriter writer = new FatalExceptionHandler.BoundedWriter(MAX_REPORT_CHARS);
		PrintWriter printWriter = new PrintWriter(writer);
		try
		{
			for (Map.Entry<String, String> entry : infos.entrySet())
			{
				printWriter.println(entry.getKey() + "=" + entry.getValue());
			}
			//printStackTrace 已包含 cause/suppressed，并处理循环引用。
			ex.printStackTrace(printWriter);
		}
		catch (FatalExceptionHandler.ReportLimitReached ignored)
		{
			writer.getBuffer().append("\n[crash report truncated]\n");
		}
		finally
		{
			printWriter.close();
		}
		String result = writer.toString();
		try
		{
			long timestamp = System.currentTimeMillis();
			String time = formatter.format(new Date());
			String fileName = "crash-" + time + "-" + timestamp + ".log";
			if (Environment.getExternalStorageState().equals(Environment.MEDIA_MOUNTED)) 
			{
				String path = Config.getDataDir()+"/logs/";
				File dir = new File(path);
				if (!dir.exists())
					dir.mkdirs();

				try (FileOutputStream fos = new FileOutputStream(path + fileName))
				{
					fos.write(result.getBytes());
				}
				Log.e("crash", result);
			}
			return fileName;
		}
		catch (Exception e)
		{
			Log.e(TAG, "an error occured while writing file...", e);
		}
		return null;
	}
}
