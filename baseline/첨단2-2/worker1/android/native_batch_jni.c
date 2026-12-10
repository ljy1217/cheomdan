#include <jni.h>
#include <stdint.h>
#include <stdlib.h>
#include <limits.h>
#include <string.h>
#include "batch_core.h"

#define DIGEST_BYTES 32

static void throw_illegal_argument(JNIEnv *env, const char *message) {
    jclass cls = (*env)->FindClass(env, "java/lang/IllegalArgumentException");
    if (cls) (*env)->ThrowNew(env, cls, message);
}

JNIEXPORT jbyteArray JNICALL
Java_org_att2_worker1_NativeBatch_digestOne(JNIEnv *env, jclass clazz,
                                             jbyteArray input) {
    (void)clazz;
    if (!input) { throw_illegal_argument(env, "record is null"); return NULL; }
    const jsize len = (*env)->GetArrayLength(env, input);
    jbyte *bytes = (*env)->GetByteArrayElements(env, input, NULL);
    if (!bytes) return NULL;
    uint8_t digest[DIGEST_BYTES];
    const int ok = att2_sha256_one((const uint8_t *)bytes, (size_t)len, digest, NULL);
    (*env)->ReleaseByteArrayElements(env, input, bytes, JNI_ABORT);
    if (!ok) { throw_illegal_argument(env, "SHA-256 failed"); return NULL; }
    jbyteArray result = (*env)->NewByteArray(env, DIGEST_BYTES);
    if (result) (*env)->SetByteArrayRegion(env, result, 0, DIGEST_BYTES, (const jbyte *)digest);
    return result;
}

JNIEXPORT jbyteArray JNICALL
Java_org_att2_worker1_NativeBatch_digestBatch(JNIEnv *env, jclass clazz,
                                               jobject direct_input,
                                               jintArray offsets_array,
                                               jintArray lengths_array) {
    (void)clazz;
    if (!direct_input || !offsets_array || !lengths_array) {
        throw_illegal_argument(env, "direct buffer and range arrays are required");
        return NULL;
    }
    uint8_t *base = (uint8_t *)(*env)->GetDirectBufferAddress(env, direct_input);
    const jlong capacity = (*env)->GetDirectBufferCapacity(env, direct_input);
    const jsize count = (*env)->GetArrayLength(env, offsets_array);
    if (!base || capacity < 0 || count != (*env)->GetArrayLength(env, lengths_array)) {
        throw_illegal_argument(env, "direct buffer or range lengths are invalid");
        return NULL;
    }
    /* NewByteArray and SetByteArrayRegion take signed jsize lengths. */
    if (count < 0 || count > INT_MAX / DIGEST_BYTES ||
        (size_t)count > SIZE_MAX / sizeof(jint) ||
        (size_t)count > SIZE_MAX / sizeof(size_t)) {
        throw_illegal_argument(env, "batch too large"); return NULL;
    }
    size_t *offsets = count ? malloc((size_t)count * sizeof(size_t)) : NULL;
    size_t *lengths = count ? malloc((size_t)count * sizeof(size_t)) : NULL;
    jbyteArray result = (*env)->NewByteArray(env, count * DIGEST_BYTES);
    uint8_t *digests = count ? malloc((size_t)count * DIGEST_BYTES) : NULL;
    jint *jni_offsets = count ? malloc((size_t)count * sizeof(jint)) : NULL;
    jint *jni_lengths = count ? malloc((size_t)count * sizeof(jint)) : NULL;
    if ((count && (!offsets || !lengths || !digests || !jni_offsets || !jni_lengths)) || !result) {
        free(offsets); free(lengths); free(digests); free(jni_offsets); free(jni_lengths);
        return NULL;
    }
    if (count) {
        (*env)->GetIntArrayRegion(env, offsets_array, 0, count, jni_offsets);
        (*env)->GetIntArrayRegion(env, lengths_array, 0, count, jni_lengths);
    }
    if ((*env)->ExceptionCheck(env)) {
        free(offsets); free(lengths); free(digests); free(jni_offsets); free(jni_lengths);
        return NULL;
    }
    int ranges_ok = 1;
    for (jsize i = 0; i < count; i++) {
        if (jni_offsets[i] < 0 || jni_lengths[i] < 0 ||
            (jlong)jni_offsets[i] > capacity ||
            (jlong)jni_lengths[i] > capacity - (jlong)jni_offsets[i]) {
            ranges_ok = 0; break;
        }
        offsets[i] = (size_t)jni_offsets[i];
        lengths[i] = (size_t)jni_lengths[i];
    }
    free(jni_offsets); free(jni_lengths);
    if (!ranges_ok) {
        free(offsets); free(lengths); free(digests);
        throw_illegal_argument(env, "batch range is negative or outside the direct buffer");
        return NULL;
    }
    const int ok = att2_sha256_batch_flat(base, (size_t)capacity, offsets, lengths,
                                          (size_t)count, digests, NULL);
    free(offsets); free(lengths);
    if (!ok) {
        free(digests);
        throw_illegal_argument(env, "SHA-256 batch processing failed");
        return NULL;
    }
    if (count) (*env)->SetByteArrayRegion(env, result, 0, count * DIGEST_BYTES, (const jbyte *)digests);
    free(digests);
    return result;
}
