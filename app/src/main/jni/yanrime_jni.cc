// JNI bridge to librime 1.19.0 + octagram for 妍键盘.
#include <jni.h>
#include <rime_api.h>

#include <cstring>
#include <cstdio>
#include <string>
#include <vector>

namespace {
RimeApi* g_api = nullptr;
RimeSessionId g_session = 0;
bool g_initialized = false;
std::string g_app_name = "rime.yan-t9";

int countCodepoints(const char* text) {
  int n = 0;
  const unsigned char* p = reinterpret_cast<const unsigned char*>(text);
  while (*p) {
    if ((*p & 0xC0) != 0x80) ++n;
    ++p;
  }
  return n;
}

std::string jstringToString(JNIEnv* env, jstring value) {
  if (!value) return std::string();
  const char* chars = env->GetStringUTFChars(value, nullptr);
  if (!chars) return std::string();
  std::string out(chars);
  env->ReleaseStringUTFChars(value, chars);
  return out;
}
}  // namespace

extern "C" JNIEXPORT jlong JNICALL
Java_com_yan_keyboard_RimeEngine_nativeOpen(JNIEnv* env, jclass, jstring sharedDir,
                                            jstring userDir, jstring prebuiltDir) {
  if (!g_api) g_api = rime_get_api();
  if (!g_api) return 0;
  if (g_initialized) {
    if (g_session != 0) {
      g_api->destroy_session(g_session);
      g_session = 0;
    }
    g_api->finalize();
    g_initialized = false;
  }
  std::string shared = jstringToString(env, sharedDir);
  std::string user = jstringToString(env, userDir);
  std::string prebuilt = jstringToString(env, prebuiltDir);
  RIME_STRUCT(RimeTraits, traits);
  traits.shared_data_dir = shared.c_str();
  traits.user_data_dir = user.c_str();
  traits.app_name = g_app_name.c_str();
  traits.min_log_level = 2;
  traits.log_dir = "";
  if (!prebuilt.empty()) traits.prebuilt_data_dir = prebuilt.c_str();
  g_api->setup(&traits);
  g_api->initialize(&traits);
  g_initialized = true;
  RimeSessionId session = g_api->create_session();
  if (!session || !g_api->select_schema(session, "yan_t9")) {
    if (session) g_api->destroy_session(session);
    g_api->finalize();
    g_initialized = false;
    return 0;
  }
  g_session = session;
  return static_cast<jlong>(session);
}

extern "C" JNIEXPORT jobjectArray JNICALL
Java_com_yan_keyboard_RimeEngine_nativeCandidates(JNIEnv* env, jclass, jlong session,
                                                  jstring digits, jint charCount,
                                                  jint limit) {
  if (!g_api || session == 0) return nullptr;
  RimeSessionId sid = static_cast<RimeSessionId>(session);
  std::string input = jstringToString(env, digits);
  g_api->clear_composition(sid);
  if (!g_api->set_input(sid, input.c_str())) return nullptr;
  std::vector<std::string> texts;
  RimeCandidateListIterator iter = {0};
  if (g_api->candidate_list_begin(sid, &iter)) {
    while (g_api->candidate_list_next(&iter)) {
      const char* text = iter.candidate.text;
      if (text && countCodepoints(text) == charCount) {
        texts.emplace_back(text);
        if (static_cast<jint>(texts.size()) >= limit) break;
      }
    }
    g_api->candidate_list_end(&iter);
  }
  jclass stringClass = env->FindClass("java/lang/String");
  if (!stringClass) return nullptr;
  jobjectArray result = env->NewObjectArray(static_cast<jsize>(texts.size()), stringClass, nullptr);
  if (!result) return nullptr;
  for (size_t i = 0; i < texts.size(); ++i) {
    jstring item = env->NewStringUTF(texts[i].c_str());
    if (item) {
      env->SetObjectArrayElement(result, static_cast<jsize>(i), item);
      env->DeleteLocalRef(item);
    }
  }
  return result;
}

extern "C" JNIEXPORT void JNICALL
Java_com_yan_keyboard_RimeEngine_nativeClose(JNIEnv*, jclass, jlong session) {
  if (!g_api) return;
  RimeSessionId sid = static_cast<RimeSessionId>(session);
  if (sid) g_api->destroy_session(sid);
  if (g_session == sid) g_session = 0;
  if (g_initialized) {
    g_api->finalize();
    g_initialized = false;
  }
}
