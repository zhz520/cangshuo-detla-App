package cn.cangshuo.delta;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;
import static cn.cangshuo.delta.Api.*;

// 接待权随在岗员工、店铺和会话指派实时变化。HTTP、媒体和游标订阅共用同一边界。
@Service
class SupportChat {
    private final Db db;
    private final Tokens tokens;
    private final HttpServletRequest request;
    private final Session session;
    SupportChat(Db db,Tokens tokens,HttpServletRequest request,Session session) {
        this.db=db;this.tokens=tokens;this.request=request;this.session=session;
    }

    private static final String DUTY="""
        SELECT f.user_id,f.staff_id,f.staff_name FROM club_staff f JOIN usr_account u USING(user_id)
          JOIN club_tenant t USING(club_id) JOIN club_member_binding b ON b.club_id=f.club_id AND b.user_id=f.user_id
          JOIN club_staff_role_rel x ON x.club_id=f.club_id AND x.staff_id=f.staff_id
          JOIN club_role r ON r.club_id=x.club_id AND r.role_id=x.role_id
        WHERE f.club_id=? AND f.staff_status='ACTIVE' AND f.work_duty_status='ON_DUTY' AND u.account_status='ACTIVE'
          AND t.club_status='ACTIVE' AND b.member_status='JOINED'
          AND (t.is_official_demo=0
            OR (t.is_official_demo=1 AND NOT EXISTS (
                SELECT 1 FROM club_member_binding h JOIN club_tenant private_club ON private_club.club_id=h.club_id
                WHERE h.user_id=f.user_id AND h.member_status='JOINED' AND private_club.is_official_demo=0)))
          AND JSON_CONTAINS(r.permissions_json,JSON_QUOTE('cs.lock'))
        """;
    private static final String NATIVE="(t.is_official_demo=1 OR u.last_active_club_id=t.club_id)";
    static final String ON_DUTY=DUTY+" AND "+NATIVE+" ";
    private static final String WEB_DUTY=DUTY+"""
        AND NOT EXISTS (SELECT 1 FROM club_staff_role_rel link JOIN club_role role_def USING(club_id,role_id)
          WHERE link.club_id=f.club_id AND link.staff_id=f.staff_id
            AND JSON_CONTAINS(role_def.permissions_json,JSON_QUOTE('%s')) FOR SHARE)
        AND NOT EXISTS (SELECT 1 FROM usr_delete_request d WHERE d.pending_user_id=f.user_id FOR SHARE)
        """.formatted(DemoController.FINAL_REFUND);
    private static final String WEB_PRESENT="""
        EXISTS (SELECT 1 FROM merchant_web_chat_presence desk JOIN usr_login_session sess USING(session_id)
          WHERE desk.club_id=f.club_id AND sess.user_id=f.user_id
            AND sess.client_type='MERCHANT_WEB' AND sess.revoked_at IS NULL
            AND sess.expires_at>UTC_TIMESTAMP(3) AND desk.observed_at>UTC_TIMESTAMP(3)-INTERVAL 60 SECOND FOR SHARE)
        """;
    static final String WEB_HANDOFF=WEB_DUTY+" AND ("+NATIVE+" OR "+WEB_PRESENT+") ";

    // 先按与登出、撤权一致的顺序锁当前账号和会话，再锁本店在职角色；等锁后只接受最新授权。
    private void lock(long club,long user,String authorization) {
        lock(club,user,tokens.verified(authorization,false),false);
    }
    boolean verifiedWeb(long club,long user) {
        if(!"MERCHANT_WEB".equals(session.client()))return false;
        require(Boolean.TRUE.equals(request.getAttribute(MerchantWebAuth.VERIFIED))
            && session.access()!=null && session.access().value()==Access.Scope.MERCHANT
            && session.user()==user && session.club()==club
            && Long.toString(club).equals(request.getHeader("X-Club-Id")),40302);
        return true;
    }
    private Tokens.Auth lockHttp(long club,long user) {
        boolean web=verifiedWeb(club,user);
        var auth=tokens.verified(web?MerchantWebAuth.authorization(request):request.getHeader("Authorization"),web);
        lock(club,user,auth,web);
        return web?auth:null;
    }
    private void lock(long club,long user,Tokens.Auth auth,boolean web) {
        require(db.find("SELECT 1 FROM usr_account WHERE user_id=? AND account_status='ACTIVE' FOR SHARE",user)!=null,40100);
        require(auth.userId()==user && db.find("""
            SELECT 1 FROM usr_login_session WHERE user_id=? AND session_id=?
              AND revoked_at IS NULL AND expires_at>UTC_TIMESTAMP(3) AND (client_type='MERCHANT_WEB')=? FOR SHARE
            """,user,auth.sessionId(),web)!=null,40100);
        require(db.find((web?WEB_DUTY:ON_DUTY)+" AND f.user_id=? LIMIT 1 FOR SHARE",club,user)!=null,40302);
    }

    @Transactional(propagation=Propagation.MANDATORY)
    public Tokens.Auth lockStaff(long club,long user) {
        return lockHttp(club,user);
    }

    // HTTP callers obtain auth from lockStaff and establish room access before observing it.
    // Concurrent observations cannot move the stored time forward more often than every 20 seconds.
    void observe(Tokens.Auth auth,long club) {
        if(auth==null || db.find("""
            SELECT 1 FROM merchant_web_chat_presence
            WHERE club_id=? AND session_id=? AND observed_at>UTC_TIMESTAMP(3)-INTERVAL 20 SECOND
            """,club,auth.sessionId())!=null)return;
        db.update("""
            INSERT INTO merchant_web_chat_presence(club_id,session_id,observed_at) VALUES(?,?,UTC_TIMESTAMP(3)) AS incoming
            ON DUPLICATE KEY UPDATE observed_at=IF(merchant_web_chat_presence.observed_at<=UTC_TIMESTAMP(3)-INTERVAL 20 SECOND,
                 incoming.observed_at,merchant_web_chat_presence.observed_at)
            """,club,auth.sessionId());
    }

    @Scheduled(fixedDelay=60_000)
    void prunePresence() {
        db.update("""
            DELETE FROM merchant_web_chat_presence WHERE observed_at<UTC_TIMESTAMP(3)-INTERVAL 10 MINUTE
            ORDER BY observed_at LIMIT 300
            """);
    }

    boolean canReplyToWebDesk(long club,long user,long room) {
        return assigned(db,club,user,room,false,false)
            && db.find(WEB_DUTY+" AND f.user_id=? AND "+WEB_PRESENT+" LIMIT 1 FOR SHARE",club,user)!=null;
    }

    // 已离开私域店的买家走本人历史订单/申诉专用入口，不再向本店客服开放旧会话。
    // 官方体验用户可无会员绑定，但不能被封禁或已加入私域店。
    static final String BUYER="""
        u.account_status='ACTIVE' AND (
            (t.is_official_demo=0 AND b.member_status='JOINED') OR
            (t.is_official_demo=1 AND COALESCE(b.member_status,'')<>'BLOCKED' AND NOT EXISTS (
                SELECT 1 FROM club_member_binding h JOIN club_tenant private_club ON private_club.club_id=h.club_id
                WHERE h.user_id=u.user_id AND h.member_status='JOINED' AND private_club.is_official_demo=0)))
        """;

    // 双方都未离开，且是该店售前/售后当前在接的一对，不认其他工作台的私聊记录。
    static final String ASSIGNED="""
        SELECT c.conversation_id FROM chat_conversation c JOIN direct_chat d USING(club_id,conversation_id)
          JOIN chat_participant p USING(club_id,conversation_id)
          JOIN chat_participant q ON q.club_id=c.club_id AND q.conversation_id=c.conversation_id AND q.user_id=c.customer_id
          JOIN club_tenant t ON t.club_id=c.club_id JOIN usr_account u ON u.user_id=c.customer_id
          LEFT JOIN club_member_binding b ON b.club_id=c.club_id AND b.user_id=c.customer_id
        WHERE c.club_id=? AND c.staff_user_id=? AND p.user_id=c.staff_user_id AND p.left_at IS NULL AND q.left_at IS NULL
          AND d.channel IN ('PRESALE','AFTERSALE')
          AND d.first_user_id=LEAST(c.customer_id,c.staff_user_id) AND d.second_user_id=GREATEST(c.customer_id,c.staff_user_id)
          AND
        """+BUYER;
    static final String OPEN=" AND c.closed_at IS NULL AND d.archived_id=0 ";

    static boolean assigned(Db db,long club,long user,long room,boolean allowClosed,boolean lock) {
        return db.find(ASSIGNED+" AND c.conversation_id=?"+(allowClosed?"":OPEN)+(lock?" FOR UPDATE":" FOR SHARE"),
            club,user,room)!=null;
    }

    // 事务仅包含数据库操作；在返回帧或写网络流之前释放锁，不让客户端网速控制事务的生命周期。
    @Transactional(isolation=Isolation.READ_COMMITTED,timeout=4,propagation=Propagation.REQUIRES_NEW)
    public boolean signal(String header,long club,long user,long room,long event,boolean closedEvent) {
        lock(club,user,header);
        if(room>0) require(assigned(db,club,user,room,false,false),40302);
        else if(event>0) return assigned(db,club,user,event,closedEvent,false);
        return true;
    }

    @Transactional(isolation=Isolation.READ_COMMITTED,timeout=4,propagation=Propagation.REQUIRES_NEW)
    public boolean webSignal(Tokens.Auth auth,long club,long room,long event,boolean closedEvent,boolean observe) {
        lock(club,auth.userId(),auth,true);
        if(room>0)require(assigned(db,club,auth.userId(),room,false,false),40302);
        else if(event>0)return assigned(db,club,auth.userId(),event,closedEvent,false);
        if(observe)observe(auth,club);
        return true;
    }
    record Attachment(String mime,byte[] bytes) {}
    @Transactional(isolation=Isolation.READ_COMMITTED,timeout=4)
    public Attachment attachment(long club,long user,long media) {
        lockHttp(club,user);
        var room=db.one(ASSIGNED+OPEN+"""
            AND EXISTS (SELECT 1 FROM chat_message m WHERE m.club_id=c.club_id
                AND m.conversation_id=c.conversation_id AND m.media_id=?)
            LIMIT 1 FOR SHARE
            """,club,user,media);
        var image=db.one("""
            SELECT f.content,f.mime_type FROM media_file f JOIN chat_message m USING(club_id,media_id)
            WHERE f.club_id=? AND f.media_id=? AND m.conversation_id=? AND f.scope='CHAT' AND f.public_path IS NULL
              AND f.mime_type IN ('image/png','image/jpeg') AND OCTET_LENGTH(f.content) BETWEEN 1 AND 5242880
            LIMIT 1 FOR SHARE
            """,club,media,room.get("conversation_id"));
        return new Attachment(image.get("mime_type").toString(),(byte[])image.get("content"));
    }
}
