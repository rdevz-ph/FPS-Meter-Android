#include <jni.h>
#include <cstdio>
#include <cstring>
#include <cerrno>
#include <memory>
#include <string>
#include <map>
#include <mutex>
#include <limits>
#include "perfetto/trace_processor/trace_processor.h"
#include "descriptor_reader.h"

using perfetto::trace_processor::TraceProcessor;
using perfetto::trace_processor::SqlValue;

namespace {
struct Session { std::unique_ptr<TraceProcessor> processor; std::unique_ptr<perfetto::trace_processor::Iterator> cursor; size_t rows = 0; size_t bytes = 0; bool load_attempted = false; bool failed = false; };
std::mutex sessions_mutex;
std::map<jlong, Session> sessions;
jlong next_handle = 1;
Session* find_session(JNIEnv* env, jlong id) {
  auto it = sessions.find(id);
  if (it != sessions.end()) return &it->second;
  jclass type = env->FindClass("java/lang/IllegalStateException");
  if (type) env->ThrowNew(type, "Invalid or closed processor handle");
  return nullptr;
}
}

static void fail(JNIEnv* env, const char* message) {
  jclass type = env->FindClass("java/lang/IllegalStateException");
  if (type) env->ThrowNew(type, message);
}

extern "C" JNIEXPORT jlong JNICALL
Java_org_perfettolab_foundation_NativeProcessor_create(JNIEnv* env, jobject) {
  auto p = TraceProcessor::CreateInstance(perfetto::trace_processor::Config{});
  if (!p) { fail(env, "Trace Processor initialization failed"); return 0; }
  std::lock_guard<std::mutex> lock(sessions_mutex);
  if (next_handle == std::numeric_limits<jlong>::max()) { fail(env, "Processor handle space exhausted"); return 0; }
  const jlong id = next_handle++;
  sessions.emplace(id, Session{std::move(p)});
  return id;
}

extern "C" JNIEXPORT void JNICALL
Java_org_perfettolab_foundation_NativeProcessor_load(JNIEnv* env, jobject, jlong handle, jstring path) {
  std::lock_guard<std::mutex> lock(sessions_mutex);
  auto* s = find_session(env, handle);
  if (!s) return;
  if (!path || s->load_attempted || s->cursor) { fail(env, "Trace load unavailable"); return; }
  s->load_attempted = true; s->failed = true;
  auto* p = s->processor.get();
  const char* name = env->GetStringUTFChars(path, nullptr);
  if (!name) return;
  FILE* f = std::fopen(name, "rb");
  const int open_error = f ? 0 : errno;
  env->ReleaseStringUTFChars(path, name);
  if (!f) { char message[256]; std::snprintf(message, sizeof(message), "Trace path fopen failed (errno=%d: %s)", open_error, std::strerror(open_error)); fail(env, message); return; }
  constexpr size_t kChunk = 1024 * 1024;
  for (;;) {
    auto data = std::make_unique<uint8_t[]>(kChunk);
    size_t count = std::fread(data.get(), 1, kChunk, f);
    if (count) { auto status = p->Parse(std::move(data), count); if (!status.ok()) { std::fclose(f); fail(env, status.c_message()); return; } }
    if (count < kChunk) { if (std::ferror(f)) { const int read_error = errno; std::fclose(f); char message[256]; std::snprintf(message, sizeof(message), "Trace read failed (errno=%d: %s)", read_error, std::strerror(read_error)); fail(env, message); return; } break; }
  }
  std::fclose(f);
  auto status = p->NotifyEndOfFile();
  if (!status.ok()) fail(env, status.c_message());
  else s->failed = false;
}

extern "C" JNIEXPORT void JNICALL
Java_org_perfettolab_foundation_NativeProcessor_loadDescriptor(JNIEnv* env, jobject, jlong handle, jint fd, jlong expected_size, jlong limit) {
  std::lock_guard<std::mutex> lock(sessions_mutex);
  auto* s = find_session(env, handle); if (!s) return;
  if (s->load_attempted || s->cursor) { fail(env, "Trace load unavailable"); return; }
  s->load_attempted = true; s->failed = true;
  std::string error; DescriptorReader reader;
  if (!reader.Open(fd, expected_size, &error, limit)) { fail(env, error.c_str()); return; }
  constexpr size_t kChunk = 1024 * 1024;
  for (;;) {
    auto data = std::make_unique<uint8_t[]>(kChunk);
    const ssize_t n = reader.Read(data.get(), kChunk, &error);
    if (n < 0) { fail(env, error.c_str()); return; }
    if (n == 0) break;
    auto status = s->processor->Parse(std::move(data), static_cast<size_t>(n));
    if (!status.ok()) { std::string msg = "Trace parsing failed: " + status.message(); fail(env, msg.c_str()); return; }
  }
  if (!reader.Verify(&error)) { fail(env, error.c_str()); return; }
  auto status = s->processor->NotifyEndOfFile();
  if (!status.ok()) { std::string msg = "Trace finalization failed: " + status.message(); fail(env, msg.c_str()); return; }
  s->failed = false;
}

extern "C" JNIEXPORT jobjectArray JNICALL
Java_org_perfettolab_foundation_NativeProcessor_query(JNIEnv* env, jobject, jlong handle, jstring sql) {
  std::lock_guard<std::mutex> lock(sessions_mutex);
  auto* s = find_session(env, handle);
  if (!s) return nullptr;
  if (!sql || s->cursor || s->failed) { fail(env, "Processor is not queryable"); return nullptr; }
  auto* p = s->processor.get();
  const char* query = env->GetStringUTFChars(sql, nullptr);
  if (!query) return nullptr;
  auto it = p->ExecuteQuery(query);
  env->ReleaseStringUTFChars(sql, query);
  jclass obj = env->FindClass("java/lang/Object");
  jclass longClass = env->FindClass("java/lang/Long");
  jclass doubleClass = env->FindClass("java/lang/Double");
  if (!obj || !longClass || !doubleClass) return nullptr;
  jmethodID longOf = env->GetStaticMethodID(longClass, "valueOf", "(J)Ljava/lang/Long;");
  jmethodID doubleOf = env->GetStaticMethodID(doubleClass, "valueOf", "(D)Ljava/lang/Double;");
  if (!longOf || !doubleOf) return nullptr;
  // This prototype intentionally returns at most one row; callers must use bounded SQL.
  jobjectArray row = nullptr;
  if (it.Next()) {
    row = env->NewObjectArray(static_cast<jsize>(it.ColumnCount()), obj, nullptr);
    if (!row) return nullptr;
    for (uint32_t i = 0; i < it.ColumnCount(); ++i) {
      SqlValue v = it.Get(i); jobject cell = nullptr;
      switch (v.type) {
        case SqlValue::kNull: break;
        case SqlValue::kLong: cell = env->CallStaticObjectMethod(longClass, longOf, static_cast<jlong>(v.long_value)); break;
        case SqlValue::kDouble: cell = env->CallStaticObjectMethod(doubleClass, doubleOf, v.double_value); break;
        case SqlValue::kString: cell = env->NewStringUTF(v.string_value); break;
        case SqlValue::kBytes: { auto bytes = env->NewByteArray(static_cast<jsize>(v.bytes_count)); if (bytes) env->SetByteArrayRegion(bytes, 0, static_cast<jsize>(v.bytes_count), static_cast<const jbyte*>(v.bytes_value)); cell = bytes; break; }
        default: fail(env, "Unsupported SQL value"); return nullptr;
      }
      if (env->ExceptionCheck()) return nullptr;
      env->SetObjectArrayElement(row, static_cast<jsize>(i), cell);
      if (cell) env->DeleteLocalRef(cell);
    }
    if (it.Next()) { fail(env, "Query returned more than one row"); return nullptr; }
  }
  if (!it.Status().ok()) { auto status = it.Status(); fail(env, status.c_message()); return nullptr; }
  return row;
}

extern "C" JNIEXPORT void JNICALL
Java_org_perfettolab_foundation_NativeProcessor_destroy(JNIEnv* env, jobject, jlong handle) {
  std::lock_guard<std::mutex> lock(sessions_mutex);
  if (!sessions.erase(handle)) fail(env, "Invalid or closed processor handle");
}

extern "C" JNIEXPORT jobjectArray JNICALL
Java_org_perfettolab_foundation_NativeProcessor_startQuery(JNIEnv* env, jobject, jlong handle, jstring sql) {
  std::lock_guard<std::mutex> lock(sessions_mutex);
  auto* s = find_session(env, handle); if (!s) return nullptr;
  if (!sql || s->cursor || s->failed) { fail(env, "Processor is not queryable"); return nullptr; }
  const char* text = env->GetStringUTFChars(sql, nullptr); if (!text) return nullptr;
  s->cursor = std::make_unique<perfetto::trace_processor::Iterator>(s->processor->ExecuteQuery(text));
  env->ReleaseStringUTFChars(sql, text); s->rows = 0; s->bytes = 0;
  auto& it = *s->cursor;
  if (it.ColumnCount() > 64) { s->cursor.reset(); fail(env, "SQL column limit exceeded"); return nullptr; }
  jclass stringClass = env->FindClass("java/lang/String"); if (!stringClass) { s->cursor.reset(); return nullptr; }
  jobjectArray cols = env->NewObjectArray(static_cast<jsize>(it.ColumnCount()), stringClass, nullptr);
  if (!cols) { s->cursor.reset(); return nullptr; }
  for (uint32_t i=0; i<it.ColumnCount(); ++i) {
    auto name=it.GetColumnName(i); s->bytes+=name.size();
    if (s->bytes>4*1024*1024 || name.size()>65536) { s->cursor.reset(); fail(env,"SQL result byte limit exceeded"); return nullptr; }
    jstring col=env->NewStringUTF(name.c_str()); if (!col) { s->cursor.reset(); return nullptr; }
    env->SetObjectArrayElement(cols,static_cast<jsize>(i),col); env->DeleteLocalRef(col);
  }
  return cols;
}

extern "C" JNIEXPORT jobjectArray JNICALL
Java_org_perfettolab_foundation_NativeProcessor_nextRow(JNIEnv* env, jobject, jlong handle) {
  std::lock_guard<std::mutex> lock(sessions_mutex);
  auto* s=find_session(env,handle); if (!s) return nullptr;
  if (!s->cursor) { fail(env,"No active SQL cursor"); return nullptr; }
  auto& it=*s->cursor;
  if (!it.Next()) { auto status=it.Status(); s->cursor.reset(); if (!status.ok()) fail(env,status.c_message()); return nullptr; }
  if (++s->rows>10000) { s->cursor.reset(); fail(env,"SQL row limit exceeded"); return nullptr; }
  jclass obj=env->FindClass("java/lang/Object"); jclass longClass=env->FindClass("java/lang/Long"); jclass doubleClass=env->FindClass("java/lang/Double"); jclass stringClass=env->FindClass("java/lang/String");
  if (!obj || !longClass || !doubleClass || !stringClass) { s->cursor.reset(); return nullptr; }
  auto longOf=env->GetStaticMethodID(longClass,"valueOf","(J)Ljava/lang/Long;"); auto doubleOf=env->GetStaticMethodID(doubleClass,"valueOf","(D)Ljava/lang/Double;");
  auto stringCtor=env->GetMethodID(stringClass,"<init>","([BLjava/lang/String;)V");
  if (!longOf || !doubleOf || !stringCtor) { s->cursor.reset(); return nullptr; }
  jobjectArray row=env->NewObjectArray(static_cast<jsize>(it.ColumnCount()),obj,nullptr); if (!row) { s->cursor.reset(); return nullptr; }
  for (uint32_t i=0; i<it.ColumnCount(); ++i) {
    auto v=it.Get(i); jobject cell=nullptr; size_t size=0;
    if (v.type==SqlValue::kString) size=std::strlen(v.string_value);
    else if (v.type==SqlValue::kBytes) size=v.bytes_count;
    else if (v.type!=SqlValue::kNull) size=8;
    if (size>65536 || s->bytes+size>4*1024*1024) { s->cursor.reset(); fail(env,"SQL result byte limit exceeded"); return nullptr; }
    s->bytes+=size;
    if (v.type==SqlValue::kLong) cell=env->CallStaticObjectMethod(longClass,longOf,static_cast<jlong>(v.long_value));
    else if (v.type==SqlValue::kDouble) cell=env->CallStaticObjectMethod(doubleClass,doubleOf,v.double_value);
    else if (v.type==SqlValue::kString || v.type==SqlValue::kBytes) {
      const auto* data=static_cast<const jbyte*>(v.type==SqlValue::kString ? static_cast<const void*>(v.string_value) : v.bytes_value);
      auto bytes=env->NewByteArray(static_cast<jsize>(size)); if (!bytes) { s->cursor.reset(); return nullptr; }
      env->SetByteArrayRegion(bytes,0,static_cast<jsize>(size),data);
      if (v.type==SqlValue::kBytes) cell=bytes;
      else { auto encoding=env->NewStringUTF("UTF-8"); if (encoding) { cell=env->NewObject(stringClass,stringCtor,bytes,encoding); env->DeleteLocalRef(encoding); } env->DeleteLocalRef(bytes); }
    }
    if (env->ExceptionCheck()) { s->cursor.reset(); return nullptr; }
    env->SetObjectArrayElement(row,static_cast<jsize>(i),cell); if (cell) env->DeleteLocalRef(cell);
  }
  return row;
}

extern "C" JNIEXPORT void JNICALL
Java_org_perfettolab_foundation_NativeProcessor_endQuery(JNIEnv* env, jobject, jlong handle) {
  std::lock_guard<std::mutex> lock(sessions_mutex); auto* s=find_session(env,handle); if (s) s->cursor.reset();
}
