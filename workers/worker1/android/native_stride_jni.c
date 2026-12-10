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

JNIEXPORT void JNICALL
Java_org_att23_worker1_NativeBatch_digestFixedBatchInto(JNIEnv *env, jclass clazz,
                                                         jobject direct_input,
                                                         jobject direct_output,
                                                         jint record_count,
                                                         jint record_bytes) {
    (void)clazz;
    if (direct_input == NULL || direct_output == NULL || record_count < 0 || record_bytes <= 0) {
        throw_exception(env, "java/lang/IllegalArgumentException",
                        "direct buffers, nonnegative count, and positive record size are required");
        return;
    }

    size_t input_bytes = 0;
    size_t output_bytes = 0;
    if (record_count > INT_MAX / (jint)ATT23_DIGEST_BYTES ||
        !att23_batch_sizes_valid((size_t)record_count, (size_t)record_bytes,
                                 &input_bytes, &output_bytes)) {
        throw_exception(env, "java/lang/IllegalArgumentException", "batch is too large");
        return;
    }

    const jlong input_capacity = (*env)->GetDirectBufferCapacity(env, direct_input);
    const jlong output_capacity = (*env)->GetDirectBufferCapacity(env, direct_output);
    uint8_t *input = (uint8_t *)(*env)->GetDirectBufferAddress(env, direct_input);
    uint8_t *output = (uint8_t *)(*env)->GetDirectBufferAddress(env, direct_output);
    if (input_capacity < 0 || output_capacity < 0 ||
        (record_count > 0 && (input == NULL || output == NULL))) {
        throw_exception(env, "java/lang/IllegalArgumentException",
                        "input and output must be direct byte buffers");
        return;
    }
    if (input_bytes > (size_t)input_capacity || output_bytes > (size_t)output_capacity) {
        throw_exception(env, "java/lang/IllegalArgumentException",
                        "fixed-width records exceed direct buffer capacity");
        return;
    }
    if (input_bytes > 0 && output_bytes > 0) {
        const uintptr_t input_start = (uintptr_t)input;
        const uintptr_t output_start = (uintptr_t)output;
        if (input_bytes > UINTPTR_MAX - input_start ||
            output_bytes > UINTPTR_MAX - output_start) {
            throw_exception(env, "java/lang/IllegalArgumentException",
                            "direct buffer address range overflow");
            return;
        }
        const uintptr_t input_end = input_start + input_bytes;
        const uintptr_t output_end = output_start + output_bytes;
        if (input_start < output_end && output_start < input_end) {
            throw_exception(env, "java/lang/IllegalArgumentException",
                            "input and output direct buffers must not overlap");
            return;
        }
    }
    if (!att23_digest_fixed_batch(input, (size_t)record_count, (size_t)record_bytes,
                                  output, NULL)) {
        if (!(*env)->ExceptionCheck(env))
            throw_exception(env, "java/lang/IllegalStateException", "SHA-256 batch failed");
    }
}
