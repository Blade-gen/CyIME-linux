// SPDX-License-Identifier: GPL-3.0-only

#include "t9_c_api.h"

#include "t9_processor.h"

extern "C" int cyime_t9_available(void)
{
    return rime::T9ProcessorRequire() != nullptr ? 1 : 0;
}

extern "C" void cyime_t9_flush(void)
{
    // The instance is created when a schema that lists t9_processor is built, so
    // this is null for every non-T9 schema; callers may invoke it blindly.
    if (rime::T9Processor *processor = rime::T9ProcessorRequire()) {
        processor->FlushRimeInput();
    }
}
