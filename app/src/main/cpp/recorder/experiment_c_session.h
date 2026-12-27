#ifndef PERFETTOLAB_C_SESSION_H
#define PERFETTOLAB_C_SESSION_H
#include "experiment_c_output.h"
#include <stdlib.h>

/* Perfetto ipc::kIPCBufferSize includes the 4-byte length prefix. Large
 * descriptor lists are possible when a peer ignores sessions_only. */
enum { C_QUERY_PAYLOAD_MAX = 128 * 1024 - 4, C_QUERY_PARTS = 8 };

/* Fixed ConsumerPort RPCs, using v51.2 wire_protocol and consumer_port schemas.
 * No generic command interface. One writer, one session, one connection.
 */
enum { C_SENT=1, C_ADMITTED=2, C_DISABLED=4, C_FREED=8, C_ABSENT=16,
       C_CLOSED=32, C_SEALED=64, C_COMPLETE=127 };
struct capture_result {
    int flags, error, stop, fd;
    int64_t used, session, capture_ms;
};
struct capture_reply {
    unsigned char bytes[C_CONSUMER_RECV_LIMIT];
    struct consumer_bytes body;
    uint64_t id;
    int more;
};
typedef int (*capture_stop)(void *);

static void c_var(unsigned char **p, uint64_t n) {
    while (n >= 128) { *(*p)++ = (unsigned char)(128 | (n & 127)); n >>= 7; }
    *(*p)++ = (unsigned char)n;
}

static int c_rpc(int fd, struct consumer_methods methods, unsigned method, unsigned id,
                 const unsigned char *data, size_t length, int writer, int64_t deadline) {
    if (length > 400 || method >= C_CONSUMER_METHOD_COUNT || (method == 4 && (writer >= 0 || length != 4)) ||
        (method >= 5 && (writer >= 0 || length)) || !methods.ids[method]) return consumer_error(EINVAL);
    unsigned char invoke[444], frame[464], *p=invoke;
    c_var(&p,8); c_var(&p,methods.service);
    c_var(&p,16); c_var(&p,methods.ids[method]);
    c_var(&p,26); c_var(&p,length);
    if (length) memcpy(p,data,length);
    p += length;
    size_t invoke_size=(size_t)(p-invoke);
    p=frame+4;
    c_var(&p,16); c_var(&p,id);
    c_var(&p,42); c_var(&p,invoke_size);
    memcpy(p,invoke,invoke_size); p+=invoke_size;
    size_t size=(size_t)(p-frame);
    uint32_t payload=(uint32_t)(size-4);
    for (unsigned i=0;i<4;i++) frame[i]=(unsigned char)(payload>>(8*i));
    if (writer<0) return consumer_io(fd,frame,size,1,deadline);
    struct iovec iov={.iov_base=frame,.iov_len=size};
    union { struct cmsghdr align; unsigned char bytes[CMSG_SPACE(sizeof(int))]; } ancillary={0};
    struct msghdr msg={.msg_iov=&iov,.msg_iovlen=1,.msg_control=ancillary.bytes,
                       .msg_controllen=sizeof(ancillary.bytes)};
    struct cmsghdr *cmsg=CMSG_FIRSTHDR(&msg);
    cmsg->cmsg_level=SOL_SOCKET; cmsg->cmsg_type=SCM_RIGHTS; cmsg->cmsg_len=CMSG_LEN(sizeof(int));
    memcpy(CMSG_DATA(cmsg),&writer,sizeof(writer));
    for (;;) {
        if (consumer_wait(fd,POLLOUT,deadline)) return -1;
        ssize_t sent=sendmsg(fd,&msg,MSG_DONTWAIT|MSG_NOSIGNAL);
        if (sent>0) return consumer_io(fd,frame+sent,size-(size_t)sent,1,deadline);
        if (!sent) return consumer_error(EPIPE);
        if (errno!=EINTR && errno!=EAGAIN && errno!=EWOULDBLOCK) return -1;
    }
}

static int c_decode_frame(int fd, struct capture_reply *reply, int64_t deadline,
                        unsigned char *bytes, size_t capacity, unsigned review_id) {
    unsigned char prefix[4];
    if (consumer_io(fd,prefix,4,0,deadline)) return -1;
    uint32_t length=0;
    for (unsigned i=0;i<4;i++) length |= (uint32_t)prefix[i]<<(8*i);
    if (!length) return consumer_error(EPROTO);
    if (length>capacity) return consumer_error(EMSGSIZE);
    if (consumer_io(fd,bytes,length,0,deadline)) return -1;
    struct consumer_bytes frame={bytes,length}, envelope={0}, data;
    int request_error=0;
    uint64_t number;
    unsigned tag;
    reply->id=0; reply->more=0; reply->body=(struct consumer_bytes){0};
    while(frame.left) {
        if (consumer_field(&frame,&tag,&number,&data)) return -1;
        if (tag==16 && !reply->id && number) reply->id=number;
        else if ((tag==50 || (review_id && tag==58)) && !envelope.cursor) {
            envelope=data;
            request_error=tag==58;
        }
        else return consumer_error(EPROTO);
    }
    if (!reply->id || !envelope.cursor) return consumer_error(EPROTO);
    if (review_id && review_id!=UINT_MAX && reply->id!=review_id) return consumer_error(EPROTO);
    if (request_error) {
        if (envelope.left && (consumer_field(&envelope,&tag,&number,&data) || tag!=10 || envelope.left))
            return consumer_error(EPROTO);
        return -3; /* correlated RequestError in review mode */
    }
    int success=-1, more=-1;
    while(envelope.left) {
        if (consumer_field(&envelope,&tag,&number,&data)) return -1;
        if (tag==8 && success<0 && number<=1) success=(int)number;
        else if (tag==16 && more<0 && number<=1) more=(int)number;
        else if (tag==26 && !reply->body.cursor) reply->body=data;
        else return consumer_error(EPROTO);
    }
    // HostImpl::Reply may serialize only has_more=false on AsyncResult::Reject.
    // Preserve default-false separately. Neither negative proves session absence.
    if (review_id && success!=1) {
        if (more==1 || reply->body.left) return consumer_error(EPROTO);
        if (success<0) return -4;
    }
    if (success!=1) return review_id ? -2 : consumer_error(EREMOTEIO);
    reply->more=more==1;
    return 0;
}

static int c_read_frame(int fd, struct capture_reply *reply, int64_t deadline,
                        unsigned char *bytes, size_t capacity) {
    return c_decode_frame(fd,reply,deadline,bytes,capacity,0);
}

static int c_read_reply(int fd, struct capture_reply *reply, int64_t deadline) {
    return c_read_frame(fd,reply,deadline,reply->bytes,sizeof(reply->bytes));
}

static int c_terminal_for(struct capture_reply *reply, unsigned id) {
    unsigned tag;
    uint64_t number;
    struct consumer_bytes data, body=reply->body;
    int disabled=0, error_seen=0;
    if (reply->id!=id || reply->more) return consumer_error(EPROTO);
    while (body.left) {
        if (consumer_field(&body,&tag,&number,&data)) return -1;
        if (tag==8 && number==1 && !disabled) disabled=1;
        else if (tag==26 && !error_seen) {
            error_seen=1;
            if (data.left) return consumer_error(EREMOTEIO);
        } else return consumer_error(EPROTO);
    }
    return disabled ? 0 : consumer_error(EPROTO);
}

static int c_terminal(struct capture_reply *reply) {
    return c_terminal_for(reply,3);
}

static int c_session(struct consumer_bytes row, const char *name, int64_t *found) {
    unsigned tag;
    uint64_t number, id=0, uid=UINT64_MAX;
    struct consumer_bytes data, key={0};
    while(row.left) {
        if (consumer_field(&row,&tag,&number,&data)) return -1;
        if ((tag>>3)==1) {
            if (tag!=8 || id || !number || number>INT64_MAX) return consumer_error(EPROTO);
            id=number;
        } else if ((tag>>3)==2) {
            if (tag!=16 || uid!=UINT64_MAX || number>INT32_MAX) return consumer_error(EPROTO);
            uid=number;
        } else if ((tag>>3)==4) {
            if (tag!=34 || key.cursor) return consumer_error(EPROTO);
            key=data;
        }
    }
    if (key.left==36 && memcmp(key.cursor,name,36)==0) {
        if (*found || !id || uid!=2000) return consumer_error(EPROTO);
        *found=(int64_t)id;
    }
    return 0;
}

enum c_session_visibility { C_VISIBILITY_UNKNOWN, C_VISIBILITY_OMITTED,
                            C_VISIBILITY_FALSE, C_VISIBILITY_TRUE };

/* sessions_only. Merge bounded response chunks without retaining other names. */
static int c_query_parts(unsigned char *scratch, int fd, struct consumer_methods methods, unsigned id, const char *name,
                   int64_t deadline, int64_t *found, int *early_terminal,
                   enum c_session_visibility *visibility) {
    static const unsigned char sessions_only[]={8,1};
    if (c_rpc(fd,methods,3,id,sessions_only,sizeof(sessions_only),-1,deadline)) return -1;
    *found=0;
    enum c_session_visibility supports=C_VISIBILITY_OMITTED;
    if (visibility) *visibility=C_VISIBILITY_UNKNOWN;
    for (unsigned count=0;count<C_QUERY_PARTS;count++) {
        struct capture_reply reply;
        if (c_read_frame(fd,&reply,deadline,scratch,C_QUERY_PAYLOAD_MAX)) return -1;
        if (reply.id==3 && early_terminal && !*early_terminal) {
            if (c_terminal(&reply)) return -1;
            *early_terminal=1;
            continue;
        }
        if (reply.id!=id) return consumer_error(EPROTO);
        struct consumer_bytes body=reply.body, state, value;
        unsigned tag;
        uint64_t number;
        if (consumer_field(&body,&tag,&number,&state) || tag!=10 || body.left)
            return consumer_error(EPROTO);
        while(state.left) {
            if (consumer_field(&state,&tag,&number,&value)) return -1;
            if ((tag>>3)==6) {
                if (tag!=50) return consumer_error(EPROTO);
                if (c_session(value,name,found)) return -1;
            }
            if ((tag>>3)==7) {
                if (tag!=56 || number>1 || supports!=C_VISIBILITY_OMITTED) return consumer_error(EPROTO);
                supports=number==1?C_VISIBILITY_TRUE:C_VISIBILITY_FALSE;
            }
        }
        if (!reply.more) {
            if (visibility) *visibility=supports;
            if (supports==C_VISIBILITY_TRUE) return 0;
            if (supports==C_VISIBILITY_FALSE && !visibility) return consumer_error(EPROTO);
            return consumer_error(EPROTONOSUPPORT);
        }
    }
    return consumer_error(EOVERFLOW);
}

/* Reuse one bounded heap buffer across all chunks. Only the scalar result
 * survives, and is authoritative only after a complete, visible response. */
static int c_query_observed(int fd, struct consumer_methods methods, unsigned id, const char *name,
                   int64_t deadline, int64_t *found, int *early_terminal,
                   enum c_session_visibility *visibility) {
    *found=0;
    if (visibility) *visibility=C_VISIBILITY_UNKNOWN;
    unsigned char *scratch=malloc(C_QUERY_PAYLOAD_MAX);
    if (!scratch) return consumer_error(ENOMEM);
    int64_t candidate=0;
    int rc=c_query_parts(scratch,fd,methods,id,name,deadline,&candidate,early_terminal,visibility);
    int saved=errno;
    free(scratch);
    if (!rc) *found=candidate;
    errno=saved;
    return rc;
}

static int c_query(int fd, struct consumer_methods methods, unsigned id, const char *name,
                   int64_t deadline, int64_t *found, int *early_terminal) {
    return c_query_observed(fd,methods,id,name,deadline,found,early_terminal,NULL);
}

static int c_active(int fd, struct consumer_methods methods, int64_t start,
                    int deadline_ms, capture_stop check, void *state, struct capture_result *out) {
    int64_t limit=start+deadline_ms, stop_deadline=0;
    int ack=0;
    for (;;) {
        int64_t now=consumer_now_ms();
        if (!stop_deadline) {
            out->stop=check(state);
            if (!out->stop && now>=limit) out->stop=4;
            if (out->stop) {
                stop_deadline=now+1000;
                if (c_rpc(fd,methods,1,5,NULL,0,-1,stop_deadline)) return -1;
            }
        }
        if (stop_deadline && now>=stop_deadline) return consumer_error(ETIMEDOUT);
        int64_t next=now+100;
        if (stop_deadline && next>stop_deadline) next=stop_deadline;
        if (consumer_wait(fd,POLLIN,next)) {
            if (errno==ETIMEDOUT) continue;
            return -1;
        }
        struct capture_reply reply;
        now=consumer_now_ms();
        int64_t frame_deadline=now+250;
        if (stop_deadline && frame_deadline>stop_deadline) frame_deadline=stop_deadline;
        if (c_read_reply(fd,&reply,frame_deadline)) return -1;
        if (reply.id==5 && stop_deadline && !ack && !reply.more && !reply.body.left) {
            ack=1;
            if (out->flags&C_DISABLED) return 0;
            continue;
        }
        if (out->flags&C_DISABLED) return consumer_error(EPROTO);
        if (c_terminal(&reply)) return -1;
        out->flags|=C_DISABLED;
        out->capture_ms=consumer_now_ms()-start;
        if (!stop_deadline || ack) return 0;
    }
}

/* Caller has already verified peer credentials and a fresh execution lease.
 * fd ownership stays with the caller. The bounded sink is returned sealed only
 * after terminal callback, FreeBuffers response and exact-session absence.
 */
static int c_output_valid(const unsigned char *config, size_t length, int deadline_ms, off_t capacity) {
    const off_t light=(deadline_ms==60600 ? 32 : deadline_ms==30600 ? 16 : 8)*1024*1024;
    const off_t diagnostic=deadline_ms==60600 ? 120000000 : (deadline_ms==30600 ? 80 : 16)*1024*1024;
    if (capacity!=light && capacity!=diagnostic) return 0;
    struct consumer_bytes data={config,length}, field;
    unsigned tag;
    uint64_t value;
    int matched=0;
    while (data.left) {
        if (consumer_field(&data,&tag,&value,&field)) return 0;
        if ((tag>>3)==10) {
            if (tag!=80 || matched || value!=(uint64_t)capacity) return 0;
            matched=1;
        }
    }
    return matched;
}

static struct capture_result c_record(int fd, struct consumer_methods methods,
        const unsigned char *config, size_t length, const char *name, int64_t latest_start,
        int deadline_ms, off_t capacity, capture_stop check, void *state) {
    struct capture_result out={.fd=-1};
    int writer=-1;
    int64_t observed;
    if (length<173 || length>384 || (deadline_ms!=5600 && deadline_ms!=30600 && deadline_ms!=60600) || strlen(name)!=36) { out.error=EINVAL; return out; }
    if (c_query(fd,methods,2,name,consumer_now_ms()+450,&observed,NULL)) goto failed;
    if (observed) {errno=EEXIST;goto failed;}
    if (!c_output_valid(config,length,deadline_ms,capacity)) {errno=EINVAL;goto failed;}
    writer=c_output_create(capacity);
    if (writer<0) goto failed;
    int64_t start=consumer_now_ms();
    out.stop=check(state);
    if (out.stop || start>=latest_start) {errno=ECANCELED;goto failed;}
    unsigned char request[388], *p=request;
    c_var(&p,10); c_var(&p,length);
    memcpy(p,config,length);
    out.flags|=C_SENT; /* A partial transport write is ambiguous. */
    if (c_rpc(fd,methods,0,3,request,(size_t)(p-request)+length,writer,start+250)) goto failed;
    int early=0;
    if (c_query(fd,methods,4,name,start+700,&out.session,&early)) goto failed;
    if (out.session) out.flags|=C_ADMITTED;
    if (early) {
        out.flags|=C_DISABLED;
        out.capture_ms=consumer_now_ms()-start;
    } else if (c_active(fd,methods,start,deadline_ms,check,state,&out)) goto failed;
    int64_t release=consumer_now_ms()+450;
    if (c_rpc(fd,methods,2,6,NULL,0,-1,release)) goto failed;
    struct capture_reply reply;
    if (c_read_reply(fd,&reply,release)) goto failed;
    if (reply.id!=6 || reply.more || reply.body.left) {errno=EPROTO;goto failed;}
    out.flags|=C_FREED;
    if (c_query(fd,methods,7,name,consumer_now_ms()+450,&observed,NULL)) goto failed;
    if (observed) {errno=EBUSY;goto failed;}
    out.flags|=C_ABSENT;
    if (!(out.flags&C_ADMITTED)) {errno=ENOMSG;goto failed;}
    out.used=c_output_seal_and_measure(writer,capacity);
    if (out.used<=0 || lseek(writer,0,SEEK_SET)!=0) goto failed;
    out.flags|=C_SEALED;
    out.fd=writer;
    return out;
failed:
    out.error=errno;
    if (writer>=0) close(writer);
    return out;
}
#endif
