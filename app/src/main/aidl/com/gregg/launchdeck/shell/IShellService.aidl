package com.gregg.launchdeck.shell;

import android.content.Intent;
import android.view.Surface;
import com.gregg.launchdeck.shell.TaskRecord;

/** 运行在系统 shell 身份下的服务接口。 */
interface IShellService {
    /** 创建一块虚拟屏幕并把画面输出到给定的接收端，返回屏幕编号，失败时抛出异常。 */
    int createDisplay(String name, in Surface surface, int width, int height, int densityDpi);

    /** 把已有虚拟屏幕的画面改为输出到新的接收端，用于接收端重建后恢复画面。 */
    void setDisplaySurface(int displayId, in Surface surface);

    /** 释放指定编号的虚拟屏幕。 */
    void releaseDisplay(int displayId);

    /** 把应用启动到指定虚拟屏幕上。 */
    void startActivity(in Intent intent, int displayId);

    /** 以自由窗口模式把应用启动到主屏幕的指定矩形区域内。 */
    void startActivityInBounds(in Intent intent, int left, int top, int right, int bottom);

    /**
     * 移动已在运行的任务。
     * displayId 为主屏幕（0）时，任务变为自由窗口并调整到给定范围；否则任务移到该虚拟屏幕并占满它。
     */
    void moveTask(int taskId, int displayId, int left, int top, int right, int bottom);

    /** 把任务原样带到前台，保留它里面已经打开的页面。 */
    void moveTaskToFront(int taskId);

    /** 把任务移到后台（最近任务里保留），不结束它，页面状态得以保留。 */
    void moveTaskToBack(int taskId);

    /** 调整任务的范围。 */
    void resizeTask(int taskId, int left, int top, int right, int bottom);

    /** 读取最近的任务列表，最多返回 max 条。 */
    List<TaskRecord> getTasks(int max);

    /** 结束指定任务。 */
    void removeTask(int taskId);

    /**
     * 向指定虚拟屏幕注入一次触摸事件。action 为 MotionEvent 的动作值。
     * oneway：发出即返回，客户端不等服务端处理；同一连接上的调用仍按发出顺序执行。
     * 失败不会传回客户端，由服务端记录日志。
     */
    oneway void injectPointer(int displayId, int action, float x, float y);

    /** 写入系统全局设置。 */
    void putGlobalSetting(String name, int value);

    /** 授予指定应用悬浮窗权限：任务栏菜单要用悬浮窗显示才能盖过主窗里的应用。 */
    void grantOverlayPermission(String packageName);

    /** 登记启动器进程的存活标志：启动器进程退出时，本服务随之退出并释放它创建的全部虚拟屏幕。 */
    void watchClient(IBinder client);

    /** 结束本服务进程。 */
    void destroy();
}
