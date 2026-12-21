package com.gregg.launchdeck.shell

import android.os.Parcel
import android.os.Parcelable

/** 最近任务列表中的一条记录。 */
class TaskRecord : Parcelable {

    var taskId: Int = 0
    var packageName: String = ""
    /** 任务所在的屏幕编号，主屏幕为 0。 */
    var displayId: Int = 0
    /** 任务顶层页面的组件名，格式为“包名/类名”。 */
    var topActivity: String = ""
    /** 任务最近一次活跃的时间（系统开机以来的毫秒数）。 */
    var lastActiveTime: Long = 0L

    constructor()

    private constructor(parcel: Parcel) {
        taskId = parcel.readInt()
        packageName = parcel.readString() ?: ""
        displayId = parcel.readInt()
        topActivity = parcel.readString() ?: ""
        lastActiveTime = parcel.readLong()
    }

    override fun writeToParcel(parcel: Parcel, flags: Int) {
        parcel.writeInt(taskId)
        parcel.writeString(packageName)
        parcel.writeInt(displayId)
        parcel.writeString(topActivity)
        parcel.writeLong(lastActiveTime)
    }

    override fun describeContents(): Int = 0

    companion object CREATOR : Parcelable.Creator<TaskRecord> {
        override fun createFromParcel(parcel: Parcel): TaskRecord = TaskRecord(parcel)

        override fun newArray(size: Int): Array<TaskRecord?> = arrayOfNulls(size)
    }
}
