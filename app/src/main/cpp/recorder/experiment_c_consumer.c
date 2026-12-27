#define _GNU_SOURCE
#include <errno.h>
#include <limits.h>
#include <poll.h>
#include <stdint.h>
#include <string.h>
#include <sys/socket.h>
#include <sys/un.h>
#include <time.h>
#include <unistd.h>

/* Research candidate. Only binds ConsumerPort and reports advertised methods.
 * No trace RPC is sent. The returned bits are protocol discovery evidence.
 */
enum {
    C_CONSUMER_ENABLE = 1,
    C_CONSUMER_DISABLE = 2,
    C_CONSUMER_FREE = 4,
    C_CONSUMER_QUERY = 8,
    C_CONSUMER_REQUIRED = C_CONSUMER_ENABLE | C_CONSUMER_DISABLE | C_CONSUMER_FREE | C_CONSUMER_QUERY,
    C_CONSUMER_OBSERVE = 16,
    C_CONSUMER_CAPABILITIES = 32,
    C_CONSUMER_METHOD_COUNT = 7,
    C_CONSUMER_RECV_LIMIT = 4096,
    C_CONSUMER_BUDGET_MS = 1000
};

static int64_t consumer_now_ms(void) {
    struct timespec now;
    if (clock_gettime(CLOCK_BOOTTIME, &now)) return -1;
    return (int64_t)now.tv_sec * 1000 + now.tv_nsec / 1000000;
}

static int consumer_error(int error) {
    errno = error;
    return -1;
}

static int consumer_wait(int fd, short events, int64_t deadline) {
    for (;;) {
        int64_t now = consumer_now_ms();
        if (now < 0) return -1;
        if (deadline <= now) return consumer_error(ETIMEDOUT);
        int64_t remaining = deadline - now;
        int timeout = remaining > INT_MAX ? INT_MAX : (int)remaining;
        struct pollfd item = {.fd = fd, .events = events};
        int rc = poll(&item, 1, timeout);
        if (rc > 0) return 0; /* The subsequent operation handles HUP and socket errors. */
        if (rc < 0 && errno != EINTR) return -1;
    }
}

static int consumer_io(int fd, void *buffer, size_t length, int send_frame,
                       int64_t deadline) {
    unsigned char *cursor = buffer;
    while (length) {
        if (consumer_wait(fd, send_frame ? POLLOUT : POLLIN, deadline)) return -1;
        ssize_t count = send_frame
            ? send(fd, cursor, length, MSG_DONTWAIT | MSG_NOSIGNAL)
            : recv(fd, cursor, length, MSG_DONTWAIT);
        if (count == 0) return consumer_error(ECONNRESET);
        if (count < 0) {
            if (errno == EINTR || errno == EAGAIN || errno == EWOULDBLOCK) continue;
            return -1;
        }
        cursor += count;
        length -= (size_t)count;
    }
    return 0;
}

struct consumer_bytes {
    const unsigned char *cursor;
    size_t left;
};

static int consumer_varint(struct consumer_bytes *in, uint64_t *value) {
    *value = 0;
    for (unsigned shift = 0; in->left && shift < 64; shift += 7) {
        unsigned char byte = *in->cursor++;
        in->left--;
        if (shift == 63 && byte > 1) return consumer_error(EPROTO);
        *value |= (uint64_t)(byte & 127) << shift;
        if (!(byte & 128)) return 0;
    }
    return consumer_error(EPROTO);
}

static int consumer_field(struct consumer_bytes *in, unsigned *tag,
                          uint64_t *number, struct consumer_bytes *payload) {
    uint64_t key;
    if (consumer_varint(in, &key) || key < 8 || key > UINT32_MAX)
        return consumer_error(EPROTO);
    *tag = (unsigned)key;
    *number = 0;
    *payload = (struct consumer_bytes){0};
    uint64_t size;
    switch (key & 7) {
    case 0: return consumer_varint(in, number);
    case 1: size = 8; break;
    case 2: if (consumer_varint(in, &size)) return -1; break;
    case 5: size = 4; break;
    default: return consumer_error(EPROTO);
    }
    if (size > in->left) return consumer_error(EPROTO);
    *payload = (struct consumer_bytes){in->cursor, (size_t)size};
    in->cursor += size;
    in->left -= (size_t)size;
    return 0;
}

static int consumer_method(struct consumer_bytes in, uint32_t *methods, uint32_t *seen, unsigned count) {
    static const char *const names[] = {
        "EnableTracing", "DisableTracing", "FreeBuffers", "QueryServiceState",
        "ObserveEvents", "QueryCapabilities", "GetTraceStats"
    };
    uint64_t id = 0, number;
    struct consumer_bytes name = {0}, payload;
    unsigned tag;
    while (in.left) {
        if (consumer_field(&in, &tag, &number, &payload)) return -1;
        if (tag >> 3 == 1) {
            if (tag != 8 || id || !number || number > UINT32_MAX)
                return consumer_error(EPROTO);
            id = number;
        } else if (tag >> 3 == 2) {
            if (tag != 18 || name.cursor || !payload.left) return consumer_error(EPROTO);
            name = payload;
        }
    }
    if (!id || !name.left) return consumer_error(EPROTO);
    for (unsigned i=0;i<count;i++) if (seen[i]==id) return consumer_error(EPROTO);
    seen[count]=(uint32_t)id;
    for (unsigned i = 0; i < sizeof(names) / sizeof(names[0]); ++i) {
        if (strlen(names[i]) != name.left || memcmp(names[i], name.cursor, name.left))
            continue;
        for (unsigned j = 0; j < sizeof(names) / sizeof(names[0]); ++j) {
            if ((i == j && methods[j]) || methods[j] == id) return consumer_error(EPROTO);
        }
        methods[i] = (uint32_t)id;
        break;
    }
    return 0;
}

struct consumer_methods { uint32_t service, ids[C_CONSUMER_METHOD_COUNT]; };
static int consumer_reply(struct consumer_bytes frame, struct consumer_methods *map) {
    unsigned tag;
    int matched_request = 0;
    uint64_t number, service = 0;
    struct consumer_bytes reply = {0}, payload;
    while (frame.left) {
        if (consumer_field(&frame, &tag, &number, &payload)) return -1;
        if (tag >> 3 == 2) {
            if (tag != 16 || number != 1 || matched_request) return consumer_error(EPROTO);
            matched_request = 1;
        } else if ((tag >> 3) >= 3 && (tag >> 3) <= 8) {
            if (tag != 34 || reply.cursor) return consumer_error(EPROTO);
            reply = payload;
        }
    }
    if (!matched_request || !reply.cursor) return consumer_error(EPROTO);
    int success = -1, has_methods = 0;
    uint32_t methods[C_CONSUMER_METHOD_COUNT] = {0};
    uint32_t seen[C_CONSUMER_RECV_LIMIT/7];
    unsigned count=0;
    while (reply.left) {
        if (consumer_field(&reply, &tag, &number, &payload)) return -1;
        switch (tag >> 3) {
        case 1:
            if (tag != 8 || success != -1 || number > 1) return consumer_error(EPROTO);
            success = (int)number;
            break;
        case 2:
            if (tag != 16 || service || !number || number > UINT32_MAX)
                return consumer_error(EPROTO);
            service = number;
            break;
        case 3:
            if (tag != 26) return consumer_error(EPROTO);
            if (count>=sizeof(seen)/sizeof(seen[0])) return consumer_error(EOVERFLOW);
            if (consumer_method(payload, methods, seen, count)) return -1;
            count++;
            has_methods = 1;
            break;
        }
    }
    /* A proto with no fields is also a valid negative BindServiceReply. */
    if (success <= 0 && !service && !has_methods)
        return consumer_error(EPROTONOSUPPORT);
    if (success != 1 || !service) return consumer_error(EPROTO);
    if (map) { map->service = (uint32_t)service; memcpy(map->ids, methods, sizeof(methods)); }
    int advertised = 0;
    for (unsigned i = 0; i < sizeof(methods) / sizeof(methods[0]); ++i)
        if (methods[i]) advertised |= 1 << i;
    return advertised;
}

static int consumer_bind_methods(int fd, int64_t deadline, struct consumer_methods *map) {
    /* Little-endian frame length, request ID 1, BindService("ConsumerPort"). */
    unsigned char request[] = {18, 0, 0, 0, 16, 1, 26, 14, 10, 12,
                               'C', 'o', 'n', 's', 'u', 'm', 'e', 'r', 'P', 'o', 'r', 't'};
    if (consumer_io(fd, request, sizeof(request), 1, deadline)) return -1;
    unsigned char prefix[4];
    if (consumer_io(fd, prefix, sizeof(prefix), 0, deadline)) return -1;
    uint32_t size = (uint32_t)prefix[0] | ((uint32_t)prefix[1] << 8)
                    | ((uint32_t)prefix[2] << 16) | ((uint32_t)prefix[3] << 24);
    if (!size || size > C_CONSUMER_RECV_LIMIT) return consumer_error(EMSGSIZE);
    unsigned char bytes[C_CONSUMER_RECV_LIMIT];
    if (consumer_io(fd, bytes, size, 0, deadline)) return -1;
    return consumer_reply((struct consumer_bytes){bytes, size}, map);
}

static int consumer_bind(int fd, int64_t deadline) {
    return consumer_bind_methods(fd, deadline, NULL);
}

#if defined(__ANDROID__) || defined(C_CAPTURE_TEST)
static int consumer_open(int64_t deadline, int *connect_error) {
    int fd = socket(AF_UNIX, SOCK_STREAM | SOCK_CLOEXEC | SOCK_NONBLOCK, 0);
    if (fd < 0) { *connect_error = errno; return -1; }
    const struct sockaddr_un address = {.sun_family = AF_UNIX,
                                       .sun_path = "/dev/socket/traced_consumer"};
    int result = connect(fd, (const struct sockaddr *)&address, sizeof(address));
    if (result < 0 && errno == EINPROGRESS) {
        result = consumer_wait(fd, POLLOUT, deadline);
        if (result == 0) {
            int pending = 0;
            socklen_t size = sizeof(pending);
            result = getsockopt(fd, SOL_SOCKET, SO_ERROR, &pending, &size);
            if (result == 0 && pending) result = consumer_error(pending);
        }
    }
    *connect_error = result < 0 ? errno : 0;
    if (result < 0) { close(fd); return -1; }
    return fd;
}

#endif
struct consumer_observation {
    int connect_error, peer_error, peer_pid, peer_uid, bind_error, methods;
    int close_error, elapsed_ms;
};

static int consumer_peer(int fd, pid_t pid, uid_t uid,
                         struct consumer_observation *observation) {
    struct ucred peer;
    socklen_t size = sizeof(peer);
    if (getsockopt(fd, SOL_SOCKET, SO_PEERCRED, &peer, &size)) return -1;
    if (size != sizeof(peer)) return consumer_error(EPROTO);
    observation->peer_pid = peer.pid;
    observation->peer_uid = (int)peer.uid;
    if (peer.pid != pid || peer.uid != uid) return consumer_error(EPERM);
    return 0;
}

/* The local client owns only this socket and never issues a trace RPC. */
static struct consumer_observation experiment_c_consumer_methods(pid_t expected_pid,
                                                                  uid_t expected_uid) {
    struct consumer_observation out = {-1, -1, -1, -1, -1, -1, -1, -1};
    int64_t start = consumer_now_ms();
    if (start < 0 || expected_pid <= 0 || expected_uid == (uid_t)-1) {
        out.connect_error = start < 0 ? errno : EINVAL;
        return out;
    }
    int64_t deadline = start + C_CONSUMER_BUDGET_MS;
    int fd = socket(AF_UNIX, SOCK_STREAM | SOCK_CLOEXEC | SOCK_NONBLOCK, 0);
    if (fd < 0) {
        out.connect_error = errno;
    } else {
        const struct sockaddr_un address = {.sun_family = AF_UNIX,
                                            .sun_path = "/dev/socket/traced_consumer"};
        int result = connect(fd, (const struct sockaddr *)&address, sizeof(address));
        /* AF_UNIX can return EAGAIN for backlog exhaustion. Preserve it. */
        if (result < 0 && errno == EINPROGRESS) {
            result = consumer_wait(fd, POLLOUT, deadline);
            if (result == 0) {
                int pending = 0;
                socklen_t size = sizeof(pending);
                result = getsockopt(fd, SOL_SOCKET, SO_ERROR, &pending, &size);
                if (result == 0 && pending) result = consumer_error(pending);
            }
        }
        out.connect_error = result < 0 ? errno : 0;
        if (result == 0) {
            result = consumer_peer(fd, expected_pid, expected_uid, &out);
            out.peer_error = result < 0 ? errno : 0;
        }
        if (result == 0) {
            result = consumer_bind(fd, deadline);
            out.bind_error = result < 0 ? errno : 0;
            if (result >= 0) out.methods = result;
        }
        out.close_error = close(fd) < 0 ? errno : 0;
    }
    int64_t end = consumer_now_ms();
    if (end >= start && end - start <= INT_MAX) out.elapsed_ms = (int)(end - start);
    return out;
}

#if defined(__ANDROID__) || defined(C_CAPTURE_TEST)
#include "experiment_c_session.h"
#include "consumer_review.h"
#ifdef __ANDROID__
#include "consumer_lifecycle.h"
#endif

struct experiment_g_observation {
    struct consumer_observation route;
    int query_error;
    enum c_session_visibility visibility;
    int64_t session;
};

static void experiment_g_query(int fd, int64_t deadline, const char *name,
                               struct experiment_g_observation *out) {
    struct consumer_methods methods={0};
    int bits=consumer_bind_methods(fd,deadline,&methods);
    out->route.bind_error=bits<0?errno:0;
    if (bits<0) return;
    out->route.methods=bits;
    if (!(bits&C_CONSUMER_QUERY)) return;
    int64_t found=0;
    if (!c_query_observed(fd,methods,2,name,deadline,&found,NULL,&out->visibility)) {
        out->query_error=0;
        out->session=found;
    } else {
        /* A fully decoded reply can omit or deny visibility without failing the RPC. */
        out->query_error=(out->visibility==C_VISIBILITY_OMITTED ||
                          out->visibility==C_VISIBILITY_FALSE)?0:errno;
    }
}
#endif
#ifdef __ANDROID__
#include <jni.h>
JNIEXPORT jintArray JNICALL
Java_org_perfettolab_acquisitionresearch_ConsumerPortQualification_bind
(JNIEnv *env, jclass klass, jint pid, jint uid) {
    (void)klass;
    struct consumer_observation out = experiment_c_consumer_methods(pid, (uid_t)uid);
    const jint values[] = {out.connect_error, out.peer_error, out.peer_pid, out.peer_uid,
                          out.bind_error, out.methods, out.close_error, out.elapsed_ms};
    jintArray result = (*env)->NewIntArray(env, sizeof(values) / sizeof(values[0]));
    if (result) (*env)->SetIntArrayRegion(env, result, 0, sizeof(values) / sizeof(values[0]), values);
    return result;
}
JNIEXPORT jlongArray JNICALL
Java_org_perfettolab_acquisitionresearch_ExperimentGQualification_probe
(JNIEnv *env, jclass klass, jint pid, jint uid, jstring name) {
    (void)klass;
    if (pid<=0 || uid<0 || !name || (*env)->GetStringUTFLength(env,name)!=36) return NULL;
    char session[37]={0};
    (*env)->GetStringUTFRegion(env,name,0,36,session);
    if ((*env)->ExceptionCheck(env)) return NULL;
    struct experiment_g_observation out={
        .route={-1,-1,-1,-1,-1,-1,-1,-1},.query_error=-1,.session=-1
    };
    int64_t start=consumer_now_ms();
    if (start<0) out.route.connect_error=errno;
    else {
        int64_t deadline=start+C_CONSUMER_BUDGET_MS;
        int fd=consumer_open(deadline,&out.route.connect_error);
        if (fd>=0) {
            if (consumer_peer(fd,pid,(uid_t)uid,&out.route)) out.route.peer_error=errno;
            else {
                out.route.peer_error=0;
                experiment_g_query(fd,deadline,session,&out);
            }
            out.route.close_error=close(fd)<0?errno:0;
        }
        int64_t end=consumer_now_ms();
        if (end>=start && end-start<=INT_MAX) out.route.elapsed_ms=(int)(end-start);
    }
    const jlong values[]={out.route.connect_error,out.route.peer_error,out.route.peer_pid,
        out.route.peer_uid,out.route.bind_error,out.route.methods,out.route.close_error,
        out.route.elapsed_ms,out.query_error,out.visibility,out.session};
    jlongArray result=(*env)->NewLongArray(env,sizeof(values)/sizeof(values[0]));
    if (result) (*env)->SetLongArrayRegion(env,result,0,sizeof(values)/sizeof(values[0]),values);
    return result;
}

struct capture_control { JNIEnv *env; jobject monitor; jmethodID first, stop; };

static void report_active(void *opaque) {
    struct capture_control *control=opaque;
    JNIEnv *env=control->env;
    jclass cls=(*env)->GetObjectClass(env,control->monitor);
    if (!cls) return;
    jmethodID notify=(*env)->GetMethodID(env,cls,"onActive","()V");
    if (notify) (*env)->CallVoidMethod(env,control->monitor,notify);
    if ((*env)->ExceptionCheck(env)) (*env)->ExceptionClear(env);
}

static int check_capture(void *opaque) {
    struct capture_control *c=opaque;
    jmethodID check=c->first ? c->first : c->stop;
    c->first=NULL; /* First check is at the EnableTracing boundary. */
    jint status=(*c->env)->CallIntMethod(c->env,c->monitor,check);
    if ((*c->env)->ExceptionCheck(c->env)) {
        (*c->env)->ExceptionClear(c->env);
        return 3;
    }
    return status;
}

JNIEXPORT jlongArray JNICALL
Java_org_perfettolab_acquisitionresearch_ConsumerPortRecording_runNative
(JNIEnv *env, jclass klass, jint pid, jint uid, jbyteArray payload, jstring name,
 jlong cutoff, jint duration_ms, jint capacity, jobject monitor) {
    (void)klass;
    jlongArray result=(*env)->NewLongArray(env,7);
    if (!result) return NULL;
    struct capture_result out={.fd=-1,.error=EINVAL};
    jclass monitor_class=(*env)->GetObjectClass(env,monitor);
    jmethodID stop=monitor_class ? (*env)->GetMethodID(env,monitor_class,"stopCode","()I") : NULL;
    jmethodID verify=monitor_class ? (*env)->GetMethodID(env,monitor_class,"peerCurrent","(J)Z") : NULL;
    jmethodID before=monitor_class ? (*env)->GetMethodID(env,monitor_class,"beforeEnableCode","()I") : NULL;
    if (!stop || !verify || !before) return NULL;
    unsigned char cfg[384];
    jsize length=(*env)->GetArrayLength(env,payload);
    char session[37]={0};
    if (pid>0 && uid>=0 && length>=173 && length<=(jsize)sizeof(cfg) && (duration_ms==5000 || duration_ms==30000 || duration_ms==60000)
        && (*env)->GetStringUTFLength(env,name)==36) {
        (*env)->GetByteArrayRegion(env,payload,0,length,(jbyte *)cfg);
        (*env)->GetStringUTFRegion(env,name,0,36,session);
        if ((*env)->ExceptionCheck(env)) return NULL;
        int64_t deadline=consumer_now_ms()+1000;
        int fd=consumer_open(deadline,&out.error);
        if (fd>=0) {
            struct consumer_observation peer={0};
            struct consumer_methods methods={0};
            if (consumer_peer(fd,pid,(uid_t)uid,&peer)) out.error=errno;
            else {
                int bits=consumer_bind_methods(fd,deadline,&methods);
                int can_record=bits>=0 && (bits&C_CONSUMER_REQUIRED)==C_CONSUMER_REQUIRED;
                if (can_record && (*env)->CallBooleanMethod(env,monitor,verify,cutoff)) {
                    struct capture_control control={env,monitor,before,stop};
                    out=c_record(fd,methods,cfg,(size_t)length,session,cutoff,duration_ms+600,capacity,check_capture,&control);
                } else out.error=bits<0 ? errno : can_record ? ESTALE : EPROTONOSUPPORT;
            }
            if (!close(fd)) out.flags|=C_CLOSED;
            else {
                if (!out.error) out.error=errno;
                if (out.fd>=0) {close(out.fd);out.fd=-1;}
            }
        }
    }
    jlong values[]={out.flags,out.error,out.stop,out.fd,out.used,out.session,out.capture_ms};
    (*env)->SetLongArrayRegion(env,result,0,7,values);
    if ((*env)->ExceptionCheck(env) && out.fd>=0) close(out.fd);
    return result;
}
JNIEXPORT jlongArray JNICALL
Java_org_perfettolab_acquisitionresearch_ConsumerPortRecording_lifecycleWithSink
(JNIEnv *env,jclass klass,jint pid,jint uid,jbyteArray payload,jstring name,jlong cutoff,
 jint mode,jboolean scripted,jobject monitor,jboolean retain,jint duration,jint capacity,jint mask) {
    (void)klass;
    if (pid<=0 || uid<0 || !payload || !name || !monitor || mode<L_CONTROL || mode>L_GLOBAL_ZERO) return NULL;
    unsigned char config[384];
    jsize length=(*env)->GetArrayLength(env,payload);
    if (length<173 || length>(jsize)sizeof(config) || (*env)->GetStringUTFLength(env,name)!=36) return NULL;
    char session[37]={0};
    (*env)->GetByteArrayRegion(env,payload,0,length,(jbyte *)config);
    (*env)->GetStringUTFRegion(env,name,0,36,session);
    if ((*env)->ExceptionCheck(env)) return NULL;
    jclass cls=(*env)->GetObjectClass(env,monitor);
    if (!cls) return NULL;
    jmethodID stop=(*env)->GetMethodID(env,cls,"stopCode","()I");
    jmethodID before=(*env)->GetMethodID(env,cls,"beforeEnableCode","()I");
    jmethodID verify=(*env)->GetMethodID(env,cls,"peerCurrent","(J)Z");
    if (!stop || !before || !verify) return NULL;
    int sealed=-1;
    if (retain && (mode!=L_CONNECTION || (duration!=5000 && duration!=30000 && duration!=60000) ||
            (mask && (mask<1 || mask>15 || !(mask&1))))) return NULL;
    struct lifecycle_run run, observer_run;
    lifecycle_init(&run);
    lifecycle_init(&observer_run);
    run.strict_legacy=observer_run.strict_legacy=retain;
    if (retain) {
        run.duration_ms=duration;
        run.capacity=capacity;
        run.required=3u|((unsigned)(mask&14)<<1);
        run.active=report_active;
    }
    int64_t deadline=consumer_now_ms()+C_CONSUMER_BUDGET_MS;
    int fd=consumer_open(deadline,&run.error);
    if (fd>=0) {
        struct consumer_observation peer={0};
        struct lifecycle_peer transport={.fd=fd,.name=session,.run=&run,.sealed_output=retain?&sealed:NULL};
        if (consumer_peer(fd,pid,(uid_t)uid,&peer)) run.error=errno;
        else {
            int methods=consumer_bind_methods(fd,deadline,&transport.methods);
            int required=C_CONSUMER_REQUIRED|C_CONSUMER_OBSERVE|C_CONSUMER_CAPABILITIES|64;
            if (methods<0) run.error=errno;
            else if ((methods&required)!=required) run.error=EPROTONOSUPPORT;
            else if (!(*env)->CallBooleanMethod(env,monitor,verify,cutoff)) run.error=ESTALE;
            else if (!(transport.scratch=malloc(C_QUERY_PAYLOAD_MAX))) run.error=ENOMEM;
            else {
                struct capture_control control={env,monitor,before,stop};
                // B v2 only. Bind a separate non-owning endpoint BEFORE EnableTracing.
                // Both streams are strictly serialized and reuse the same bounded receive buffer.
                struct lifecycle_peer observer={.fd=-1,.name=session,.run=&observer_run,.scratch=transport.scratch};
                if (mode==L_CONNECTION) {
                    struct consumer_observation other={0};
                    int error=0;
                    observer.fd=consumer_open(deadline,&error);
                    if (observer.fd<0) error=error?error:ECONNREFUSED;
                    else if (consumer_peer(observer.fd,pid,(uid_t)uid,&other)) error=errno?errno:ESTALE;
                    else {
                        int bits=consumer_bind_methods(observer.fd,deadline,&observer.methods);
                        if (bits<0) error=errno?errno:EPROTO;
                        else if ((bits&(C_CONSUMER_QUERY|64))!=(C_CONSUMER_QUERY|64)) error=EPROTONOSUPPORT;
                        else transport.observer=&observer;
                    }
                    if (!transport.observer) observer_run.error=error?error:EPROTO;
                }
                if (observer_run.error) run.error=observer_run.error;
                else if (lifecycle_sequence(&transport,mode,scripted,config,(size_t)length,cutoff,check_capture,&control))
                    run.error=errno;
                if (observer.fd>=0) {
                    struct consumer_observation other={0};
                    unsigned char pending;
                    if (recv(observer.fd,&pending,1,MSG_PEEK|MSG_DONTWAIT)<0 && errno==EAGAIN &&
                        !consumer_peer(observer.fd,pid,(uid_t)uid,&other)) observer_run.flags|=L_SOCKET_LIVE;
                    if (!close(observer.fd)) observer_run.flags|=L_SOCKET_CLOSED;
                }
                // A live SO_PEERCRED socket plus no EOF through the final response.
                unsigned char byte;
                ssize_t peek=recv(fd,&byte,1,MSG_PEEK|MSG_DONTWAIT);
                if (peek<0 && errno==EAGAIN && !consumer_peer(fd,pid,(uid_t)uid,&peer))
                    run.flags|=L_SOCKET_LIVE;
                free(transport.scratch);
            }
        }
        if (!close(fd)) run.flags|=L_SOCKET_CLOSED;
        else if (!run.error) run.error=errno;
    }
    jlong values[61]={run.flags,run.step,run.error,run.stop,run.capture_ms,run.bytes,
        run.active_sources,run.active_all,lifecycle_pattern(&run,mode),run.expected.count,
        run.expected.sizes[0],run.expected.sizes[1]};
    for (unsigned i=0;i<4;i++) {
        struct lifecycle_sample row=run.phase[i];
        unsigned at=12+7*i;
        values[at]=row.state.result;
        values[at+1]=row.state.total;
        values[at+2]=row.state.started;
        values[at+3]=row.state.visible;
        values[at+4]=row.stats_result;
        values[at+5]=row.geometry;
        values[at+6]=row.stats.count;
    }
    if ((*env)->ExceptionCheck(env)) {
        if (sealed>=0) close(sealed);
        return NULL;
    }
    int count=40;
    if (mode==L_CONNECTION) {
        values[count++]=observer_run.error;
        values[count++]=observer_run.flags;
        for (int i=2;i<=3;i++) {
            struct lifecycle_sample *s=&observer_run.phase[i];
            values[count++]=s->state.result;
            values[count++]=s->state.total;
            values[count++]=s->state.started;
            values[count++]=s->state.visible;
            values[count++]=s->stats_result;
            values[count++]=s->stats.count;
        }
    }
    if (retain) {
        values[count++]=sealed;
        // Forensics only. Keep accepted owner/observer rows and descriptor index unchanged.
        values[count++]=run.startup_seen;
        values[count++]=run.startup_all;
        for (unsigned i=1;i<=2;i++) {
            values[count++]=run.phase[i].stats.sizes[0];
            values[count++]=run.phase[i].stats.sizes[1];
        }
    }
    jlongArray out=(*env)->NewLongArray(env,count);
    if (out) (*env)->SetLongArrayRegion(env,out,0,count,values);
    if ((!out || (*env)->ExceptionCheck(env)) && sealed>=0) close(sealed);
    return out;
}

JNIEXPORT jlong JNICALL
Java_org_perfettolab_acquisitionresearch_ExperimentCRecovery_query
(JNIEnv *env, jclass klass, jint pid, jint uid, jstring name, jboolean require_recorder) {
    (void)klass;
    if (pid<=0 || uid<0 || !name || (*env)->GetStringUTFLength(env,name)!=36) return -EINVAL;
    char session[37]={0};
    (*env)->GetStringUTFRegion(env,name,0,36,session);
    if ((*env)->ExceptionCheck(env)) return -EINVAL;
    int error=0;
    int64_t deadline=consumer_now_ms()+1000, found=0;
    int fd=consumer_open(deadline,&error);
    if (fd<0) return -error;
    struct consumer_observation peer={0};
    struct consumer_methods methods={0};
    if (consumer_peer(fd,pid,(uid_t)uid,&peer)) error=errno;
    else {
        int bits=consumer_bind_methods(fd,deadline,&methods);
        if (bits<0) error=errno;
        else if (!(bits&C_CONSUMER_QUERY) || (require_recorder && (bits&C_CONSUMER_REQUIRED)!=C_CONSUMER_REQUIRED)) error=EPROTONOSUPPORT;
        else if (c_query(fd,methods,2,session,deadline,&found,NULL)) error=errno;
    }
    if (close(fd) && !error) error=errno;
    return error ? -error : found;
}
#endif
