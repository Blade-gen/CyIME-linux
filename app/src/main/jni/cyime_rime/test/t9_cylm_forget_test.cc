// Standalone host test. Link with the host replay's rime-static and dependencies.
// Use the production queue, locking and cache, replacing only the CyLM model calls.
#define cylm_learn probe_learn
#define cylm_forget probe_forget
#define cylm_adapt_save probe_save
#define cylm_decode2 probe_decode
#define cylm_cancel probe_cancel
#include "../t9_cylm_sentence.cc"
#include <future>
#include <iostream>

namespace {
std::set<std::string> learned;
int saved = 0, decoded = 0;
}  // namespace

extern "C" int probe_learn(CylmModel*, const char* text, double) {
  learned.insert(text);
  return 1;
}
extern "C" int probe_forget(CylmModel*, const char* text) {
  return static_cast<int>(learned.erase(text));
}
extern "C" int probe_save(CylmModel*, const char*) { return ++saved; }
extern "C" void probe_cancel(CylmSession*) {}
extern "C" int probe_decode(CylmSession*, const char*, int, const char*, char* out, int) {
  ++decoded;
  out[0] = learned.count("葑") ? 'X' : 'O';
  out[1] = 0;
  return 1;
}

int main() {
  using namespace std::chrono_literals;
  auto& worker = rime::CylmWorker::Instance();
  // Opaque handles are only used as keys by the probe.
  auto* model = reinterpret_cast<CylmModel*>(&saved);
  auto* session = reinterpret_cast<CylmSession*>(&decoded);
  worker.LearnInto(model, "test");
  auto decode = [&](const std::string& input) {
    double wait = 0, ms = 0;
    bool late = false, ready = false;
    return worker.Decode(session, input, true, "解", 2s, &wait, &ms, &late, &ready);
  };
  std::promise<void> entered, release;
  worker.Run([&] {
    entered.set_value();
    release.get_future().wait();
  });
  if (entered.get_future().wait_for(2s) != std::future_status::ready) return 1;
  worker.Learn(model, "葑");
  worker.Learn(model, "指导");
  // A failed forget must leave both pending entries intact for the retry.
  const int busy = rime::T9CylmForget("葑", 1);
  release.set_value();
  if (busy != -1) return 2;
  const bool lost = decode("3364") != std::string("X\0", 2);
  if (lost) {
    // Report both regressions on older builds. Restore the lost row before
    // testing the separate same-input cache path, then fail even if it passes.
    std::cerr << "timeout removed pending learn\n";
    worker.Learn(model, "葑");
    if (decode("336") != std::string("X\0", 2) || decode("3364") != std::string("X\0", 2)) return 2;
  }
  const int before = decoded;
  if (decode("3364") != std::string("X\0", 2) || decoded != before) return 3;
  if (rime::T9CylmForget("葑", 1000) != 1 || saved != 1) return 4;
  if (decode("3364") != std::string("O\0", 2) || decoded != before + 1) {
    std::cerr << "stale candidate after forget, new decodes: " << decoded - before << "\n";
    return 5;
  }
  if (lost || !learned.count("指导")) return 2;
  // Whichever side acquires the model lock first, success must cancel the
  // queued commit or remove its effect. No detached batch can re-learn it.
  for (int i = 0; i < 100; ++i) {
    worker.Learn(model, "葑");
    if (rime::T9CylmForget("葑", 1000) != 1) return 6;
    if (decode("3364") != std::string("O\0", 2) || !learned.count("指导")) return 7;
  }
  std::cout << "CyLM forget: timeout, retry, cache and queued commits passed\n";
}
