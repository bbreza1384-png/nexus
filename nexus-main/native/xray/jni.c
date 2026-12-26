#include <jni.h>
#include <stdlib.h>
#include <string.h>
#include "_cgo_export.h"

static JavaVM *vm;
static jobject protector;
static jmethodID protect_method;

JNIEXPORT jint JNICALL JNI_OnLoad(JavaVM *jvm, void *reserved) {
    vm = jvm;
    return JNI_VERSION_1_6;
}

/* Called from Go threads, which are usually not attached to the VM. */
int nexusProtect(int fd) {
    JNIEnv *env = NULL;
    int attached = 0;
    if (protector == NULL) return 0;
    if ((*vm)->GetEnv(vm, (void **)&env, JNI_VERSION_1_6) != JNI_OK) {
        if ((*vm)->AttachCurrentThread(vm, &env, NULL) != JNI_OK) return 0;
        attached = 1;
    }
    jboolean ok = (*env)->CallBooleanMethod(env, protector, protect_method, (jint)fd);
    if ((*env)->ExceptionCheck(env)) {
        (*env)->ExceptionClear(env);
        ok = JNI_FALSE;
    }
    if (attached) (*vm)->DetachCurrentThread(vm);
    return ok == JNI_TRUE;
}

/* Bytes, not jstring: native messages are UTF-8, which NewStringUTF does not accept in general. */
static jbyteArray to_bytes(JNIEnv *env, char *text) {
    if (text == NULL) return NULL;
    jsize length = (jsize)strlen(text);
    jbyteArray result = (*env)->NewByteArray(env, length);
    if (result != NULL) (*env)->SetByteArrayRegion(env, result, 0, length, (const jbyte *)text);
    free(text);
    return result;
}

JNIEXPORT jbyteArray JNICALL Java_app_nexusvpn_engine_XrayNative_start(
        JNIEnv *env, jobject self, jbyteArray config, jint tun_fd, jobject callback) {
    if (protector == NULL) {
        jclass type = (*env)->GetObjectClass(env, callback);
        protect_method = (*env)->GetMethodID(env, type, "protect", "(I)Z");
        if (protect_method == NULL) return NULL; /* the pending NoSuchMethodError is thrown in Kotlin */
        protector = (*env)->NewGlobalRef(env, callback);
    }
    jsize length = (*env)->GetArrayLength(env, config);
    char *text = (char *)calloc((size_t)length + 1, 1);
    if (text == NULL) return to_bytes(env, strdup("out of memory"));
    (*env)->GetByteArrayRegion(env, config, 0, length, (jbyte *)text);
    char *error = nexusStart(text, tun_fd);
    free(text);
    return to_bytes(env, error);
}

JNIEXPORT void JNICALL Java_app_nexusvpn_engine_XrayNative_stop(JNIEnv *env, jobject self) {
    nexusStop();
}

JNIEXPORT jlongArray JNICALL Java_app_nexusvpn_engine_XrayNative_stats(JNIEnv *env, jobject self) {
    long long up = 0, down = 0;
    if (!nexusStats(&up, &down)) return NULL;
    jlong values[2] = {up, down};
    jlongArray result = (*env)->NewLongArray(env, 2);
    if (result != NULL) (*env)->SetLongArrayRegion(env, result, 0, 2, values);
    return result;
}

JNIEXPORT jbyteArray JNICALL Java_app_nexusvpn_engine_XrayNative_version(JNIEnv *env, jobject self) {
    return to_bytes(env, nexusVersion());
}
