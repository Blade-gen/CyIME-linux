// SPDX-License-Identifier: GPL-3.0-only
//
// C entry points for the t9 plugin, so the engine can drive T9 without pulling
// in librime's private headers or the T9Processor class definition.
//
// Why this file exists: T9 is asynchronous. T9Processor::SendToRime() only marks
// a pending action; the engine call that actually feeds Rime happens later in
// T9Processor::FlushRimeInput(). The Android client does that from Java via JNI
// (RimeEngine.kt calls nativeT9FlushRimeInput after every processKey). The Linux
// engine has no JNI layer, so the plugin exposes the same two operations as plain
// C functions and the engine declares them itself — no shared headers needed.
#ifndef CYIME_T9_C_API_H_
#define CYIME_T9_C_API_H_

#ifdef __cplusplus
extern "C" {
#endif

// True when a T9Processor exists for the current schema. Returns false for any
// other schema, so the engine can call this unconditionally.
int cyime_t9_available(void);

// Applies whatever T9Processor::SendToRime() queued. Must be called after every
// key event while a T9 schema is active; without it the keys are accepted but
// Rime never sees the converted pinyin and the preedit stays empty.
void cyime_t9_flush(void);

#ifdef __cplusplus
}
#endif

#endif  // CYIME_T9_C_API_H_
