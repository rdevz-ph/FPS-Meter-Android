// Read-only, on-demand ConsumerPort observation. Only scalar evidence crosses JNI.
enum review_index {
    CONNECT, PEER, BIND, SERVICE, FIRST_ID, CAPS=FIRST_ID+C_CONSUMER_METHOD_COUNT,
    HAS_CAPS, OUTPUT_PATH, CLONE_SUPPORTED, EVENTS, STATS, BUFFER_ROWS,
    STATE, TOTAL, STARTED, VISIBLE, PARTS, RECHECK, CLOSED, REVIEW_SIZE
};

static int review_fields(struct consumer_bytes in, unsigned method, int64_t *out) {
    unsigned tag;
    uint64_t n;
    struct consumer_bytes data;
    while (in.left) {
        if (consumer_field(&in,&tag,&n,&data)) return -1;
        unsigned field=tag>>3;
        int index=-1;
        if (method==3) {
            if (field==3) index=TOTAL;
            if (field==4) index=STARTED;
            if (field==7) index=VISIBLE;
        } else if (method==5) {
            if (field==1) index=HAS_CAPS;
            if (field==3) index=OUTPUT_PATH;
            if (field==4) index=CLONE_SUPPORTED;
            if (field==2) {
                if (tag!=16 && tag!=18) return consumer_error(EPROTO);
                if (tag==18 && !data.left) continue;
                do {
                    if (tag==18 && consumer_varint(&data,&n)) return -1;
                    if (n>62) return consumer_error(EOVERFLOW);
                    if (out[EVENTS]<0) out[EVENTS]=0;
                    out[EVENTS]|=INT64_C(1)<<n;
                } while(data.left);
            }
        } else if (field==1) {
            if (tag!=10) return consumer_error(EPROTO);
            out[BUFFER_ROWS]++;
        }
        if (index>=0) {
            if ((tag&7) || n>INT_MAX || ((index!=TOTAL && index!=STARTED) && n>1)
                    || out[index]!=-1) return consumer_error(EPROTO);
            out[index]=(int64_t)n;
        }
    }
    return 0;
}

static int review_call(int fd, struct consumer_methods methods, unsigned method, unsigned id,
                       unsigned char *scratch, int64_t deadline, int64_t *out) {
    if (method!=3 && method!=5 && method!=6) return EINVAL;
    if (!methods.ids[method]) return -1;
    // Request full service state. sessions_only can omit counters.
    if (c_rpc(fd,methods,method,id,NULL,0,-1,deadline)) return errno;
    int64_t pending[REVIEW_SIZE];
    memcpy(pending,out,sizeof(pending));
    if (method==6) pending[BUFFER_ROWS]=0;
    for (int part=1;part<=C_QUERY_PARTS;part++) {
        struct capture_reply reply;
        int decoded=c_decode_frame(fd,&reply,deadline,scratch,C_QUERY_PAYLOAD_MAX,id);
        if (decoded==-1) return errno;
        if (decoded<0) return part>1 ? EPROTO : decoded;
        if (method!=3 && reply.more) return EPROTO;
        struct consumer_bytes body=reply.body, value;
        unsigned tag;
        uint64_t n;
        if (consumer_field(&body,&tag,&n,&value) || tag!=10 || body.left) return EPROTO;
        if (review_fields(value,method,pending)) return errno;
        if (!reply.more) {
            if (method==3) {
                if (pending[TOTAL]>=0 && pending[STARTED]>pending[TOTAL]) return EPROTO;
                pending[PARTS]=part;
            }
            memcpy(out,pending,sizeof(pending));
            return 0;
        }
    }
    return EOVERFLOW;
}

static void review_endpoint(int fd, int64_t deadline, int64_t *out) {
    struct consumer_methods methods={0};
    int mask=consumer_bind_methods(fd,deadline,&methods);
    out[BIND]=mask<0?errno:0;
    if (mask<0) return;
    out[SERVICE]=methods.service;
    for (int i=0;i<C_CONSUMER_METHOD_COUNT;i++) out[FIRST_ID+i]=methods.ids[i];
    unsigned char *scratch=malloc(C_QUERY_PAYLOAD_MAX);
    if (!scratch) {out[CAPS]=ENOMEM;return;}
    const unsigned calls[]={5,6,3};
    const unsigned indices[]={CAPS,STATS,STATE};
    for (unsigned i=0;i<3;i++) {
        int result=review_call(fd,methods,calls[i],i+2,scratch,deadline,out);
        out[indices[i]]=result;
        if (result>0) break;
    }
    free(scratch);
}

#ifdef __ANDROID__
#include <jni.h>
JNIEXPORT jlongArray JNICALL
Java_org_perfettolab_acquisitionresearch_ExperimentGQualification_review
(JNIEnv *env,jclass klass,jint pid,jint uid) {
    (void)klass;
    if (pid<=0 || uid<0) return NULL;
    int64_t out[REVIEW_SIZE];
    for (int i=0;i<REVIEW_SIZE;i++) out[i]=-1;
    int error=0;
    int64_t deadline=consumer_now_ms()+C_CONSUMER_BUDGET_MS;
    int fd=consumer_open(deadline,&error);
    out[CONNECT]=error;
    if (fd>=0) {
        struct consumer_observation observed={0};
        out[PEER]=consumer_peer(fd,pid,(uid_t)uid,&observed)?errno:0;
        if (!out[PEER]) {
            review_endpoint(fd,deadline,out);
            unsigned char byte;
            if (consumer_peer(fd,pid,(uid_t)uid,&observed)) out[RECHECK]=errno;
            else {
                ssize_t n=recv(fd,&byte,1,MSG_PEEK|MSG_DONTWAIT);
                out[RECHECK]=n==0?ECONNRESET:n>0?EPROTO:errno==EAGAIN?0:errno;
            }
        }
        out[CLOSED]=close(fd)?errno:0;
    }
    jlongArray values=(*env)->NewLongArray(env,REVIEW_SIZE);
    if (values) (*env)->SetLongArrayRegion(env,values,0,REVIEW_SIZE,out);
    return values;
}
#endif
