package com.kingzcheung.xime.service;

/** :asr 里语音模型装进内存或被卸掉时通知输入法；收到后用 isDictationResident 问现在能不能马上说。 */
oneway interface IAsrResidencyCallback {
    void onResidencyChanged();
}
