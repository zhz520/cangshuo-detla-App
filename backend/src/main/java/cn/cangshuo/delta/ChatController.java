package cn.cangshuo.delta;

import java.util.*;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.web.bind.annotation.*;
import static cn.cangshuo.delta.Access.Scope.*;
import static cn.cangshuo.delta.Api.*;
import static cn.cangshuo.delta.Db.*;

import org.springframework.context.ApplicationEventPublisher;

@RestController
@Access(MEMBER)
@RequestMapping("/api/v1/conversations")
class ChatController {
    private final Db db;
    private final Session s;
    private final Writes writes;
    private final ApplicationEventPublisher events;
    ChatController(Db db,Session s,Writes writes,ApplicationEventPublisher events){
        this.db=db;this.s=s;this.writes=writes;this.events=events;
    }
    record Direct(@Pattern(regexp="[0-9]{7,8}") String bossShortId,@Positive Long playerId) {}
    record Message(@NotBlank @Size(max=64) String clientMessageId,@Size(max=2000) String body,@Positive Long mediaId) {}
    record NewMessage(long club,long conversation,long messageId) {}

    @PostMapping @Access(value=MEMBER,write=true)
    Api<?> direct(@Valid @RequestBody Direct body) {
        require((body.bossShortId()==null)!=(body.playerId()==null),40000);
        return writes.run(body,()->{
            var other=db.one("""
                SELECT u.user_id FROM usr_account u JOIN club_member_binding b USING(user_id)
                LEFT JOIN club_player_profile p USING(club_id,user_id)
                WHERE b.club_id=? AND u.account_status='ACTIVE' AND b.member_status='JOINED' AND
                 (u.boss_short_id=? OR (p.player_profile_id=? AND p.audit_status='APPROVED'))
                """,s.club(),body.bossShortId(),body.playerId());
            long peer=num(other,"user_id"),uid=s.user();
            require(peer!=uid,40000);
            long a=Math.min(uid,peer),b=Math.max(uid,peer);
            var prior=db.find("SELECT conversation_id conversationId FROM direct_chat WHERE club_id=? AND first_user_id=? AND second_user_id=? FOR UPDATE",s.club(),a,b);
            if(prior!=null)return prior;
            long cid=id();
            db.update("INSERT INTO chat_conversation(club_id,conversation_id,subject) VALUES(?,?,'私聊')",s.club(),cid);
            db.update("INSERT INTO direct_chat(club_id,first_user_id,second_user_id,conversation_id) VALUES(?,?,?,?)",s.club(),a,b,cid);
            for(long u:List.of(a,b)) db.update("INSERT INTO chat_participant(club_id,conversation_id,user_id) VALUES(?,?,?)",s.club(),cid,u);
            return Map.of("conversationId",cid);
        });
    }
    @GetMapping
    Api<?> inbox() {
        return ok(db.list("""
            SELECT c.conversation_id conversationId,COALESCE(b.club_nickname,c.subject) name,
              (SELECT MAX(sent_at) FROM chat_message m WHERE m.club_id=c.club_id AND m.conversation_id=c.conversation_id) lastAt
            FROM chat_participant p JOIN chat_conversation c USING(club_id,conversation_id)
            JOIN chat_participant q ON q.club_id=p.club_id AND q.conversation_id=p.conversation_id AND q.user_id<>p.user_id
            LEFT JOIN club_member_binding b ON b.club_id=p.club_id AND b.user_id=q.user_id AND b.member_status='JOINED'
            WHERE p.club_id=? AND p.user_id=? AND p.left_at IS NULL ORDER BY lastAt DESC,c.created_at DESC LIMIT 100
            """,s.club(),s.user()));
    }
    @GetMapping("/{id}/messages")
    Api<?> messages(@PathVariable long id,@RequestParam(defaultValue="0") long after) {
        db.one("SELECT 1 FROM chat_participant WHERE club_id=? AND conversation_id=? AND user_id=? AND left_at IS NULL",s.club(),id,s.user());
        return ok(db.list("""
            SELECT m.message_id messageId,m.body,m.sent_at sentAt,(m.sender_id=?) mine,f.mime_type mime,
             CONCAT('/api/v1/club/media/',m.club_id,'/',m.media_id) url
            FROM chat_message m LEFT JOIN media_file f USING(club_id,media_id)
            WHERE m.club_id=? AND m.conversation_id=? AND m.message_id>? ORDER BY m.message_id LIMIT 100
            """,s.user(),s.club(),id,after));
    }
    @PostMapping("/{id}/messages") @Access(value=MEMBER,write=true)
    Api<?> send(@PathVariable long id,@RequestBody @Valid Message msg){
        return writes.run(List.of(id,msg),()->{
            require(msg.mediaId()!=null || msg.body()!=null && !msg.body().isBlank(),40000);
            db.one("""
                SELECT 1 FROM chat_conversation c JOIN chat_participant p USING(club_id,conversation_id)
                WHERE c.club_id=? AND c.conversation_id=? AND p.user_id=? AND p.left_at IS NULL FOR UPDATE
                """,s.club(),id,s.user());
            if(msg.mediaId()!=null) db.one("""
                SELECT 1 FROM media_file WHERE club_id=? AND media_id=? AND scope='CHAT' AND owner_user_id=?
                """,s.club(),msg.mediaId(),s.user());
            long mid=db.number("SELECT COALESCE(MAX(message_id),0)+1 FROM chat_message WHERE club_id=? AND conversation_id=? FOR UPDATE",s.club(),id);
            db.update("""
                INSERT INTO chat_message(club_id,conversation_id,message_id,sender_id,client_message_id,body,media_id)
                VALUES(?,?,?,?,?,?,?)
                """,s.club(),id,mid,s.user(),msg.clientMessageId(),msg.body(),msg.mediaId());
            events.publishEvent(new NewMessage(s.club(),id,mid));
            return Map.of("messageId",mid);
        });
    }
}
