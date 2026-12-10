#include <jni.h>
#include <limits.h>
#include <stdint.h>

#include "stride_batch.h"

static void throw_exception(JNIEnv *env, const char *class_name, const char *message) {
    jclass cls = (*env)->FindClass(env, class_name);
    if (cls != NULL) {
        (*env)->ThrowNew(env, cls, message);
        (*env)->DeleteLocalRef(env, cls);
    }
}

JNIEXPORT jbyteArray JNICALL
Java_org_att23_worker1_NativeBatch_digestOne(JNIEnv *env, jclass clazz,
                                              jbyteArray record) {
    (void)clazz;
    if (record == NULL) {
        throw_exception(env, "java/lang/IllegalArgumentException", "record is null");
        return NULL;
    }

    const jsize length = (*env)->GetArrayLength(env, record);
    if ((size_t)length > ATT23_MAX_RECORD_INPUT_BYTES) {
        throw_exception(env, "java/lang/IllegalArgumentException", "record exceeds input byte limit");
        return NULL;
    }
    jbyte *bytes = (*env)->GetByteArrayElements(env, record, NULL);
    if (bytes == NULL) return NULL; /* Preserve a pending VM allocation exception. */

    uint8_t digest[ATT23_DIGEST_BYTES];
    const int ok = att2_sha256_one((const uint8_t *)bytes, (size_t)length, digest, NULL);
    (*env)->ReleaseByteArrayElements(env, record, bytes, JNI_ABORT);
    if (!ok) {
        throw_exception(env, "java/lang/IllegalStateException", "SHA-256 failed");
        return NULL;
    }

    jbyteArray result = (*env)->NewByteArray(env, (jsize)ATT23_DIGEST_BYTES);
    if (result == NULL) return NULL;
    (*env)->SetByteArrayRegion(env, result, 0, (jsize)ATT23_DIGEST_BYTES,
                               (const jbyte *)digest);
    return (*env)->ExceptionCheck(env) ? NULL : result;
}

JNIEXPORT jbyteArray JNICALL
Java_org_att23_worker1_NativeBatch_digestFixedBatch(JNIEnv *env, jclass clazz,
                                                     jobject direct_input,
                                                     jint record_count,
                                                     jint record_bytes) {
    (void)clazz;
    if (direct_input == NULL || record_count < 0 || record_bytes <= 0) {
        throw_exception(env, "java/lang/IllegalArgumentException",
                        "direct buffer, nonnegative count, and positive record size are required");
        return NULL;
    }

    /* NewByteArray and SetByteArrayRegion use signed jsize lengths. */
    size_t input_bytes = 0;
    size_t output_bytes = 0;
    if (record_count > INT_MAX / (jint)ATT23_DIGEST_BYTES ||
        !att23_batch_sizes_valid((size_t)record_count, (size_t)record_bytes,
                                 &input_bytes, &output_bytes)) {
        throw_exception(env, "java/lang/IllegalArgumentException", "batch is too large");
        return NULL;
    }

    const jlong capacity = (*env)->GetDirectBufferCapacity(env, direct_input);
    uint8_t *input = (uint8_t *)(*env)->GetDirectBufferAddress(env, direct_input);
    if (capacity < 0 || (record_count > 0 && input == NULL)) {
        throw_exception(env, "java/lang/IllegalArgumentException",
                        "input must be a direct byte buffer");
        return NULL;
    }

    const size_t count = (size_t)record_count;
    const size_t width = (size_t)record_bytes;
    if (count > (size_t)capacity / width) {
        throw_exception(env, "java/lang/IllegalArgumentException",
                        "fixed-width records exceed direct buffer capacity");
        return NULL;
    }

    (void)input_bytes;
    const jsize output_length = (jsize)output_bytes;
    jbyteArray result = (*env)->NewByteArray(env, output_length);
    if (result == NULL) return NULL;
    if (count == 0) return result;

    /*
     * Write directly through the JNI array-elements view. The VM may expose
     * the Java array storage or a temporary copy; mode 0 commits either form.
     */
    jbyte *digests = (*env)->GetByteArrayElements(env, result, NULL);
    if (digests == NULL) return NULL; /* Preserve a pending VM allocation exception. */

    const int ok = att23_digest_fixed_batch(input, count, width,
                                             (uint8_t *)digests, NULL);
    if (!ok) {
        /* The result is not returned. Discard a VM copy, or abandon the new array. */
        (*env)->ReleaseByteArrayElements(env, result, digests, JNI_ABORT);
        if (!(*env)->ExceptionCheck(env))
            throw_exception(env, "java/lang/IllegalStateException", "SHA-256 batch failed");
        return NULL;
    }

    /* Mode 0 commits writes and releases a possible temporary copy. */
    (*env)->ReleaseByteArrayElements(env, result, digests, 0);
    return (*env)->ExceptionCheck(env) ? NULL : result;
}
