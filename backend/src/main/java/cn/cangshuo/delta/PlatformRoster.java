package cn.cangshuo.delta;

import java.util.*;
import jakarta.validation.constraints.*;
import org.springframework.stereotype.Service;
import static cn.cangshuo.delta.Api.*;
import static cn.cangshuo.delta.Db.*;

@Service
class PlatformRoster {
    private final Db db;
    private final PlatformSession web;
    PlatformRoster(Db db,PlatformSession web){this.db=db;this.web=web;}

    enum Action { SAVE, PUBLISH, OFFLINE, FREEZE, ARCHIVE, APPROVE, REJECT }
    record Change(@NotNull Action action,@Size(max=100) String name,@Size(max=128) String game,
        @Size(max=64) String groupName,@Size(max=256) String title,@Size(max=512) String specialty,@Size(max=1000) String bio,
        @Positive Long avatarId,@Positive Long coverId,@Positive Long voiceId,Boolean clearVoice,
        @Size(max=9) List<@Positive @NotNull Long> album,@Min(0) @Max(1000000) Long level,
        @Positive @Max(2147483647) Long priceCents,Boolean available) {}
    private static String source(long club) {
        return club==1?"""
            SELECT player_id id,name,game,group_name groupName,title,specialty,bio,available,catalog_state status,
                catalog_revision revision,avatar_id IS NOT NULL hasAvatar,cover_id IS NOT NULL hasCover,
                voice_id IS NOT NULL hasVoice,COALESCE(JSON_LENGTH(album),0) albumCount
            FROM demo_talent WHERE club_id=? AND catalog_state<>'ARCHIVED'
            """:"""
            SELECT p.player_profile_id id,p.stage_nickname name,p.game,p.title_badge title,p.specialty_badge specialty,
                p.honor_slogan bio,p.level_id levelId,p.price_cents priceCents,p.audit_status status,p.version revision,
                p.catalog_hold held,p.avatar_media_id IS NOT NULL hasAvatar,
                p.voice_media_id IS NOT NULL OR p.live_voice_revision IS NOT NULL hasVoice,
                COALESCE(JSON_LENGTH(p.catalog_album),0) albumCount
            FROM club_player_profile p JOIN usr_account u ON p.user_id=u.user_id
            WHERE p.club_id=? AND p.audit_status<>'TERMINATED' AND u.account_status<>'DELETED'
            """;
    }
    private String version(long club,Map<String,Object> row){return GovernanceKeys.sha(web.encode(List.of("roster",club,row)));}
    List<Map<String,Object>> list(long club,int start) {
        var rows=db.list(source(club)+" ORDER BY id DESC LIMIT 21 OFFSET ?",club,start);
        for(var row:rows)row.put("version",version(club,row));
        return rows;
    }
    private int validateAsset(long club,long id,boolean voice) {
        PlatformCatalogMedia.permitted(db,club,id);
        var f=db.one("""
            SELECT mime_type,voice_sec FROM media_file WHERE club_id=? AND media_id=? AND platform_actor IS NOT NULL
              AND scope='STORE' AND public_path IS NULL AND content IS NOT NULL AND bytes_count=OCTET_LENGTH(content)
              AND BINARY sha256=BINARY SHA2(content,256) FOR SHARE
            """,club,id);
        if(voice) {
            require("audio/wav".equals(f.get("mime_type"))&&f.get("voice_sec")!=null,40000);
            return (int)num(f,"voice_sec");
        }
        require(Set.of("image/jpeg","image/png").contains(f.get("mime_type")),40000);
        return 0;
    }
    private String images(long club,Change v) {
        if(v.avatarId()!=null)validateAsset(club,v.avatarId(),false);
        if(v.coverId()!=null)validateAsset(club,v.coverId(),false);
        if(v.album()==null)return null;
        require(new HashSet<>(v.album()).size()==v.album().size(),40000);
        var urls=new ArrayList<String>();
        for(long id:v.album()) {
            validateAsset(club,id,false);
            urls.add("/api/v1/club/media/"+club+"/"+id);
        }
        return web.encode(urls);
    }
    Object edit(long club,PlatformOperationsDesk.Card input) {
        var v=input.value();
        require(db.find("""
            SELECT 1 FROM club_tenant WHERE club_id=? AND club_status='ACTIVE'
              AND NOT EXISTS(SELECT 1 FROM gov_close_request WHERE club_id=?) FOR SHARE
            """,club,club)!=null,40906);
        boolean create=input.id()==null;
        long id=create?Db.id():input.id();
        String current="";
        if(create)require(club==1&&v.action()==Action.SAVE,40000);
        else {
            var old=db.one(source(club)+(club==1?" AND player_id=?":" AND p.player_profile_id=?")+" FOR UPDATE",club,id);
            require(input.version().equals(version(club,old)),40907);
            current=old.get("status").toString();
        }
        if(v.action()==Action.SAVE)require(v.name()!=null&&!v.name().isBlank()&&v.game()!=null&&!v.game().isBlank()
            &&v.title()!=null&&v.bio()!=null&&v.specialty()!=null&&(!Boolean.TRUE.equals(v.clearVoice())||v.voiceId()==null),40000);
        if(club==1)demo(id,current,create,v);else profile(club,id,current,v);
        PlatformOperationsDesk.audit(db,web.actor(),club,club==1?"DEMO_CARD":"PROFILE",id,null,v.action().name(),input.reason());
        return Map.of("clubId",club,"id",id);
    }
    private void demo(long id,String current,boolean create,Change v) {
        if(v.action()!=Action.SAVE) {
            String next=switch(v.action()) {
                case PUBLISH -> "PUBLISHED";
                case OFFLINE -> "OFFLINE";
                case FREEZE -> "FROZEN";
                case ARCHIVE -> "ARCHIVED";
                default -> throw fail(40000);
            };
            require(!next.equals(current),40907);
            if(!next.equals("PUBLISHED"))require(db.find("""
                SELECT 1 FROM demo_order WHERE club_id=1 AND designation=?
                    AND status NOT IN ('CANCELLED','REFUNDED','COMPLETED') LIMIT 1 FOR UPDATE
                """,id)==null,40906);
            else {
                var row=db.one("SELECT avatar_id,cover_id,voice_id FROM demo_talent WHERE club_id=1 AND player_id=?",id);
                require(row.get("avatar_id")!=null,40907);
                for(String key:List.of("avatar_id","cover_id","voice_id"))
                    if(row.get(key)!=null)PlatformCatalogMedia.permitted(db,1,num(row,key));
            }
            db.update("""
                UPDATE demo_talent SET catalog_state=?,available=IF(?='PUBLISHED',?,0),
                    catalog_revision=catalog_revision+1 WHERE club_id=1 AND player_id=?
                """,next,next,Boolean.TRUE.equals(v.available()),id);
            return;
        }
        require(v.groupName()!=null&&!v.groupName().isBlank()&&v.level()==null&&v.priceCents()==null,40000);
        String album=images(1,v);
        int seconds=v.voiceId()==null?0:validateAsset(1,v.voiceId(),true);
        if(create) {
            require(v.avatarId()!=null,40000);
            db.update("""
                INSERT INTO demo_talent(club_id,player_id,name,game,group_name,title,bio,specialty,order_count,
                    designation_bps,available,avatar_id,cover_id,voice_id,voice_sec,album,catalog_state)
                VALUES(1,?,?,?,?,?,?,?,0,0,0,?,?,?,?,?,'OFFLINE')
                """,id,v.name(),v.game(),v.groupName(),v.title(),v.bio(),v.specialty(),v.avatarId(),v.coverId(),v.voiceId(),seconds,album);
        } else {
            boolean replace=v.voiceId()!=null||Boolean.TRUE.equals(v.clearVoice());
            db.update("""
                UPDATE demo_talent SET name=?,game=?,group_name=?,title=?,bio=?,specialty=?,
                   available=IF(catalog_state='PUBLISHED',?,0),avatar_id=COALESCE(?,avatar_id),cover_id=COALESCE(?,cover_id),
                   voice_id=IF(?,?,voice_id),voice_sec=IF(?,?,voice_sec),album=COALESCE(?,album),catalog_revision=catalog_revision+1
                WHERE club_id=1 AND player_id=?
                """,v.name(),v.game(),v.groupName(),v.title(),v.bio(),v.specialty(),Boolean.TRUE.equals(v.available()),
                v.avatarId(),v.coverId(),replace,v.voiceId(),replace,seconds,album,id);
        }
    }
    private void profile(long club,long id,String current,Change v) {
        var p=db.one("""
            SELECT p.*,u.age_status,u.account_status,b.member_status
            FROM club_player_profile p JOIN usr_account u USING(user_id)
            LEFT JOIN club_member_binding b ON b.club_id=p.club_id AND b.user_id=p.user_id
            WHERE p.club_id=? AND p.player_profile_id=? FOR UPDATE
            """,club,id);
        long uid=num(p,"user_id");
        if(v.action()==Action.APPROVE||v.action()==Action.PUBLISH||v.action()==Action.SAVE) {
            require(!"MINOR".equals(p.get("age_status")),40319);
            require("ACTIVE".equals(p.get("account_status"))&&"ADULT_VERIFIED".equals(p.get("age_status"))
                &&"JOINED".equals(p.get("member_status")),40318);
            require(db.find("SELECT 1 FROM usr_delete_request WHERE pending_user_id=? FOR SHARE",uid)==null,40906);
        }
        // Real identity comes only from the existing, signed, same-shop player application.
        if(v.action()==Action.SAVE) {
            require(Set.of("APPROVED","FROZEN").contains(current)&&v.name().length()<=64&&v.game().length()<=64
                &&v.title().length()<=32&&v.bio().length()<=128&&v.specialty().length()<=32&&v.coverId()==null
                &&v.priceCents()!=null&&v.level()!=null,40000);
            require(db.find("""
                SELECT 1 FROM player_card_revision WHERE club_id=? AND player_profile_id=?
                    AND state IN ('WAIT_SCAN','WAIT_OWNER') LIMIT 1 FOR UPDATE
                """,club,id)==null,40906);
            MerchantOperations.checkOpenWork(db,club,id,uid);
            String album=images(club,v);
            boolean replace=v.voiceId()!=null||Boolean.TRUE.equals(v.clearVoice());
            int seconds=v.voiceId()==null?0:validateAsset(club,v.voiceId(),true);
            db.update("""
                UPDATE club_player_profile SET stage_nickname=?,game=?,title_badge=?,honor_slogan=?,specialty_badge=?,
                  price_cents=?,level_id=?,avatar_media_id=COALESCE(?,avatar_media_id),catalog_album=COALESCE(?,catalog_album),
                  voice_media_id=IF(?,?,voice_media_id),voice_duration_sec=IF(?,?,voice_duration_sec),
                  live_voice_revision=IF(?,NULL,live_voice_revision),version=version+1
                WHERE club_id=? AND player_profile_id=?
                """,v.name(),v.game(),v.title(),v.bio(),v.specialty(),v.priceCents(),v.level(),v.avatarId(),album,
                replace,v.voiceId(),replace,seconds,replace,club,id);
            return;
        }
        String next=switch(v.action()) {
            case APPROVE,REJECT -> {
                require(current.equals("PENDING"),40907);
                if(v.action()==Action.APPROVE)db.one("""
                    SELECT 1 FROM player_application a JOIN media_file f ON f.club_id=a.club_id
                      AND f.media_id=a.proof_media_id AND f.owner_user_id=a.user_id
                    WHERE a.club_id=? AND a.player_profile_id=? AND a.user_id=? AND
                    """+MerchantReviewHints.PRIVATE_APPLICATION_IMAGE+" AND BINARY LOWER(f.sha256)=BINARY SHA2(f.content,256) FOR SHARE",club,id,uid);
                yield v.action()==Action.APPROVE?"APPROVED":"REJECTED";
            }
            case PUBLISH -> {require(current.equals("FROZEN")&&flag(p,"catalog_hold"),40907);yield "APPROVED";}
            case FREEZE,OFFLINE -> {require("APPROVED".equals(current),40907);yield "FROZEN";}
            case ARCHIVE -> {
                require(Set.of("FROZEN","APPROVED").contains(current),40907);
                for(String k:List.of("withdrawable_cents","pending_settle_cents","frozen_withdraw_cents","deposit_paid_cents"))
                    require(num(p,k)==0,40906);
                require(db.find("""
                    SELECT 1 FROM player_earning WHERE club_id=? AND player_profile_id=? AND recovery_due_cents>0
                    UNION ALL SELECT 1 FROM player_deposit WHERE club_id=? AND player_profile_id=? AND state NOT IN ('REFUNDED','CLOSED')
                    UNION ALL SELECT 1 FROM fin_player_withdraw WHERE club_id=? AND player_profile_id=?
                      AND withdraw_status NOT IN ('MANUAL_PAID','AUTO_PAID','SUCCEEDED','REJECTED','FAILED','CLOSED') LIMIT 1
                    """,club,id,club,id,club,id)==null,40906);
                yield "TERMINATED";
            }
            default -> throw fail(40000);
        };
        if(Set.of("FROZEN","TERMINATED").contains(next))MerchantOperations.checkOpenWork(db,club,id,uid);
        db.update("""
            UPDATE club_player_profile SET audit_status=?,catalog_hold=?,version=version+1,work_duty_status='OFF_DUTY'
            WHERE club_id=? AND player_profile_id=?
            """,next,next.equals("FROZEN"),club,id);
    }
}
