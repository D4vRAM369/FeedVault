// Puente JNI entre Kotlin (translate/BergamotNative.kt) y slimt, el motor que ejecuta los modelos Bergamot
// de Mozilla. Inspirado en el wrapper de Offline Translator (David Ventura, GPL-3.0-or-later): la detección
// de capas viene de ahí. Cualquier excepción de C++ vuelve a Kotlin como IllegalStateException: un modelo
// roto nunca debe cerrar la app.
#include <jni.h>
#include <zstd.h>

#include <cstdio>
#include <cstring>
#include <memory>
#include <mutex>
#include <string>
#include <vector>

#include "slimt/Io.hh"
#include "slimt/slimt.hh"

namespace {

using ModelPtr = std::shared_ptr<slimt::Model>;

std::string str(JNIEnv* env, jstring s) {
  if (s == nullptr) return {};
  const char* chars = env->GetStringUTFChars(s, nullptr);
  std::string out(chars);
  env->ReleaseStringUTFChars(s, chars);
  return out;
}

// El texto viaja como byte[] en UTF-8 de verdad. GetStringUTFChars/NewStringUTF usan el «UTF-8 modificado»
// de Java: un emoji iría como dos trozos de 3 bytes (SentencePiece lo leería como basura) y un emoji de 4 bytes
// en la salida haría abortar a CheckJNI en las builds depurables.
std::string bytes(JNIEnv* env, jbyteArray array) {
  const jsize len = env->GetArrayLength(array);
  std::string out(static_cast<size_t>(len), '\0');
  env->GetByteArrayRegion(array, 0, len, reinterpret_cast<jbyte*>(out.data()));
  return out;
}

jbyteArray to_bytes(JNIEnv* env, const std::string& s) {
  jbyteArray out = env->NewByteArray(static_cast<jsize>(s.size()));
  env->SetByteArrayRegion(out, 0, static_cast<jsize>(s.size()), reinterpret_cast<const jbyte*>(s.data()));
  return out;
}

void fail(JNIEnv* env, const std::string& message) {
  env->ThrowNew(env->FindClass("java/lang/IllegalStateException"), message.c_str());
}

// slimt no lee la arquitectura del modelo: contamos las capas por el nombre de sus parámetros
// (encoder_l1_…, decoder_l4_…). Con la configuración «tiny» por defecto, un modelo base-memory (4 capas
// de decoder) traduce basura sin dar error.
void detect_layers(const std::string& path, size_t& encoder, size_t& decoder) {
  slimt::io::MmapFile mmap(path);
  for (const auto& item : slimt::io::load_items(mmap.data())) {
    auto take = [&](const char* prefix, size_t& out) {
      const size_t len = std::strlen(prefix);
      if (item.name.compare(0, len, prefix) != 0) return;
      size_t n = 0, pos = len;
      while (pos < item.name.size() && item.name[pos] >= '0' && item.name[pos] <= '9') {
        n = n * 10 + static_cast<size_t>(item.name[pos++] - '0');
      }
      if (pos > len && n > out) out = n;
    };
    take("encoder_l", encoder);
    take("decoder_l", decoder);
  }
}

// Un solo servicio para toda la app; Kotlin ya serializa las llamadas, el mutex es la red de seguridad.
std::mutex service_mutex;
slimt::Blocking& service() {
  static slimt::Blocking instance(slimt::Config{});
  return instance;
}

}  // namespace

extern "C" {

JNIEXPORT jlong JNICALL Java_com_d4vram_feedvault_translate_BergamotNative_loadModel(
    JNIEnv* env, jobject, jstring model, jstring vocabulary, jstring targetVocabulary, jstring shortlist) {
  try {
    slimt::Package<std::string> package{
        .model = str(env, model),
        .vocabulary = str(env, vocabulary),
        .target_vocabulary = str(env, targetVocabulary),
        .shortlist = str(env, shortlist),
        .ssplit = "",
    };
    slimt::Model::Config config = slimt::preset::tiny();
    size_t encoder = 0, decoder = 0;
    detect_layers(package.model, encoder, decoder);
    if (encoder > 0) config.encoder_layers = encoder;
    if (decoder > 0) config.decoder_layers = decoder;
    return reinterpret_cast<jlong>(new ModelPtr(std::make_shared<slimt::Model>(config, package)));
  } catch (const std::exception& e) {
    fail(env, std::string("loadModel: ") + e.what());
  } catch (...) {
    fail(env, "loadModel: unknown error");
  }
  return 0;
}

JNIEXPORT void JNICALL Java_com_d4vram_feedvault_translate_BergamotNative_freeModel(JNIEnv*, jobject, jlong handle) {
  delete reinterpret_cast<ModelPtr*>(handle);
}

// models: uno (directo) o dos (pivote por inglés: origen→en y en→destino).
JNIEXPORT jobjectArray JNICALL Java_com_d4vram_feedvault_translate_BergamotNative_translateUtf8(
    JNIEnv* env, jobject, jlongArray models, jobjectArray texts) {
  try {
    const jsize count = env->GetArrayLength(models);
    std::vector<jlong> handles(count);
    env->GetLongArrayRegion(models, 0, count, handles.data());
    if (count < 1 || count > 2) {
      fail(env, "translate: expected 1 or 2 models");
      return nullptr;
    }

    std::vector<std::string> sources;
    const jsize n = env->GetArrayLength(texts);
    for (jsize i = 0; i < n; ++i) {
      auto text = static_cast<jbyteArray>(env->GetObjectArrayElement(texts, i));
      sources.push_back(bytes(env, text));
      env->DeleteLocalRef(text);
    }

    std::vector<slimt::Response> responses;
    {
      std::lock_guard<std::mutex> lock(service_mutex);
      const ModelPtr& first = *reinterpret_cast<ModelPtr*>(handles[0]);
      responses = count == 1 ? service().translate(first, std::move(sources), slimt::Options{})
                             : service().pivot(first, *reinterpret_cast<ModelPtr*>(handles[1]), std::move(sources),
                                               slimt::Options{});
    }

    jobjectArray out = env->NewObjectArray(static_cast<jsize>(responses.size()), env->FindClass("[B"), nullptr);
    for (size_t i = 0; i < responses.size(); ++i) {
      jbyteArray s = to_bytes(env, responses[i].target.text);
      env->SetObjectArrayElement(out, static_cast<jsize>(i), s);
      env->DeleteLocalRef(s);
    }
    return out;
  } catch (const std::exception& e) {
    fail(env, std::string("translate: ") + e.what());
  } catch (...) {
    fail(env, "translate: unknown error");
  }
  return nullptr;
}

// Descomprime un .zst a otro archivo por bloques (los modelos ocupan ~30 MB: nunca enteros en memoria).
JNIEXPORT void JNICALL Java_com_d4vram_feedvault_translate_BergamotNative_decompressZstd(
    JNIEnv* env, jobject, jstring source, jstring target) {
  const std::string in_path = str(env, source), out_path = str(env, target);
  std::unique_ptr<FILE, int (*)(FILE*)> in(std::fopen(in_path.c_str(), "rb"), std::fclose);
  std::unique_ptr<FILE, int (*)(FILE*)> out(std::fopen(out_path.c_str(), "wb"), std::fclose);
  if (!in || !out) {
    fail(env, "decompressZstd: cannot open files");
    return;
  }
  std::unique_ptr<ZSTD_DStream, size_t (*)(ZSTD_DStream*)> stream(ZSTD_createDStream(), ZSTD_freeDStream);
  std::vector<char> in_buf(ZSTD_DStreamInSize()), out_buf(ZSTD_DStreamOutSize());
  size_t last = 0;
  size_t read;
  while ((read = std::fread(in_buf.data(), 1, in_buf.size(), in.get())) > 0) {
    ZSTD_inBuffer input{in_buf.data(), read, 0};
    while (input.pos < input.size) {
      ZSTD_outBuffer output{out_buf.data(), out_buf.size(), 0};
      last = ZSTD_decompressStream(stream.get(), &output, &input);
      if (ZSTD_isError(last)) {
        fail(env, std::string("decompressZstd: ") + ZSTD_getErrorName(last));
        return;
      }
      if (std::fwrite(out_buf.data(), 1, output.pos, out.get()) != output.pos) {
        fail(env, "decompressZstd: write failed");
        return;
      }
    }
  }
  if (last != 0) fail(env, "decompressZstd: truncated input");
}

}  // extern "C"
