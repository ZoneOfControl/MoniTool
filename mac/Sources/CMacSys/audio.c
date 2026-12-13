// Master volume and mute of the default output device (Core Audio).
#include "CMacSys.h"

#include <AudioToolbox/AudioServices.h>
#include <CoreAudio/CoreAudio.h>

static AudioDeviceID default_output(void) {
    AudioObjectPropertyAddress a = {kAudioHardwarePropertyDefaultOutputDevice, kAudioObjectPropertyScopeGlobal,
                                    kAudioObjectPropertyElementMain};
    AudioDeviceID dev = kAudioObjectUnknown;
    UInt32 sz = sizeof(dev);
    if (AudioObjectGetPropertyData(kAudioObjectSystemObject, &a, 0, NULL, &sz, &dev) != noErr) return kAudioObjectUnknown;
    return dev;
}

static AudioObjectPropertyAddress addr(AudioObjectPropertySelector sel, AudioObjectPropertyElement el) {
    AudioObjectPropertyAddress a = {sel, kAudioDevicePropertyScopeOutput, el};
    return a;
}

int mt_volume_get(float *vol, int *mute) {
    AudioDeviceID dev = default_output();
    if (dev == kAudioObjectUnknown) return -1;
    Float32 v = -1;
    UInt32 sz = sizeof(v);
    AudioObjectPropertyAddress a = addr(kAudioHardwareServiceDeviceProperty_VirtualMainVolume, kAudioObjectPropertyElementMain);
    if (!AudioObjectHasProperty(dev, &a) || AudioObjectGetPropertyData(dev, &a, 0, NULL, &sz, &v) != noErr) {
        // devices without a virtual main volume: average the first two channels
        Float32 sum = 0;
        int n = 0;
        for (UInt32 ch = 1; ch <= 2; ch++) {
            AudioObjectPropertyAddress c = addr(kAudioDevicePropertyVolumeScalar, ch);
            Float32 x;
            sz = sizeof(x);
            if (AudioObjectHasProperty(dev, &c) && AudioObjectGetPropertyData(dev, &c, 0, NULL, &sz, &x) == noErr) { sum += x; n++; }
        }
        v = n ? sum / n : -1;
    }
    *vol = v;
    UInt32 m = 0;
    sz = sizeof(m);
    AudioObjectPropertyAddress ma = addr(kAudioDevicePropertyMute, kAudioObjectPropertyElementMain);
    *mute = AudioObjectHasProperty(dev, &ma) && AudioObjectGetPropertyData(dev, &ma, 0, NULL, &sz, &m) == noErr ? (int)m : 0;
    return v >= 0 ? 0 : -1;
}

int mt_volume_set(float vol) {
    AudioDeviceID dev = default_output();
    if (dev == kAudioObjectUnknown) return -1;
    if (vol < 0) vol = 0;
    if (vol > 1) vol = 1;
    Float32 v = vol;
    AudioObjectPropertyAddress a = addr(kAudioHardwareServiceDeviceProperty_VirtualMainVolume, kAudioObjectPropertyElementMain);
    OSStatus r = -1;
    if (AudioObjectHasProperty(dev, &a)) r = AudioObjectSetPropertyData(dev, &a, 0, NULL, sizeof(v), &v);
    if (r != noErr) {
        for (UInt32 ch = 1; ch <= 2; ch++) {
            AudioObjectPropertyAddress c = addr(kAudioDevicePropertyVolumeScalar, ch);
            if (AudioObjectHasProperty(dev, &c) && AudioObjectSetPropertyData(dev, &c, 0, NULL, sizeof(v), &v) == noErr) r = noErr;
        }
    }
    if (r == noErr && vol > 0) mt_mute_set(0);
    return r == noErr ? 0 : -1;
}

int mt_mute_set(int mute) {
    AudioDeviceID dev = default_output();
    if (dev == kAudioObjectUnknown) return -1;
    UInt32 m = mute ? 1 : 0;
    AudioObjectPropertyAddress a = addr(kAudioDevicePropertyMute, kAudioObjectPropertyElementMain);
    if (!AudioObjectHasProperty(dev, &a)) return -1;
    return AudioObjectSetPropertyData(dev, &a, 0, NULL, sizeof(m), &m) == noErr ? 0 : -1;
}
