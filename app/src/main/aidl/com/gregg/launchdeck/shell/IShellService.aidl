package com.gregg.launchdeck.shell;

import android.content.Intent;
import android.view.Surface;

/** 运行在系统 shell 身份下的服务接口。 */
interface IShellService {
    /** 用给定的画面接收端创建虚拟屏幕，返回屏幕编号，失败时抛出异常。 */
    int createDisplay(in Surface surface, int width, int height, int densityDpi);

    /** 把应用启动到指定虚拟屏幕上。 */
    void startActivity(in Intent intent, int displayId);

    /** 以自由窗口模式把应用启动到主屏幕的指定矩形区域内。 */
    void startActivityInBounds(in Intent intent, int left, int top, int right, int bottom);

    /** 向指定虚拟屏幕注入一次触摸事件。action 为 MotionEvent 的动作值。 */
    void injectPointer(int displayId, int action, float x, float y);

    /** 释放虚拟屏幕。 */
    void releaseDisplay();

    /** 结束本服务进程。 */
    void destroy();
}