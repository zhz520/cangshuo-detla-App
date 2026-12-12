package cn.cangshuo.delta;

import java.util.*;
import org.apache.ibatis.annotations.*;

// club_id 由 TenantLineInnerInterceptor 注入；全局身份和忙碌行只返回可展示字段。
@Mapper
interface StoreMapper {
    @Select("SELECT club_id clubId,club_name clubName,notice_text notice,rating_score rating,is_official_demo official FROM club_tenant WHERE club_status='ACTIVE'")
    Map<String,Object> shop();

    @Select("""
        SELECT announcement_id announcementId,title,summary,highlight,pinned,published_at publishedAt
        FROM club_announcement WHERE published_at<=UTC_TIMESTAMP(3) AND (withdrawn_at IS NULL OR withdrawn_at>UTC_TIMESTAMP(3))
        ORDER BY pinned DESC,published_at DESC,announcement_id DESC LIMIT #{size} OFFSET #{offset}
        """)
    List<Map<String,Object>> news(int size,int offset);

    @Select("""
        SELECT announcement_id announcementId,title,summary,highlight,body,pinned,published_at publishedAt
        FROM club_announcement WHERE announcement_id=#{id} AND published_at<=UTC_TIMESTAMP(3)
        AND (withdrawn_at IS NULL OR withdrawn_at>UTC_TIMESTAMP(3))
        """)
    Map<String,Object> announcement(long id);

    @Select("""
        SELECT p.player_profile_id playerId,p.stage_nickname name,p.game,p.price_cents priceCents,
          p.title_badge title,p.designation_bps designationBps,u.boss_short_id bossShortId,
          COALESCE(b.pretty_id,0) prettyId,p.rating_avg rating,p.paid_order_count orderCount,p.specialty_badge specialty,p.honor_slogan bio,
          CONCAT('/api/v1/club/media/',p.club_id,'/',p.avatar_media_id) avatarUrl,
          CONCAT('/api/v1/club/media/',p.club_id,'/',p.voice_media_id) voiceUrl,p.voice_duration_sec voiceSec,
          CASE WHEN g.active_serving_count>0 THEN 'BUSY' WHEN p.work_duty_status='ON_DUTY' THEN 'IDLE' ELSE 'OFF_DUTY' END status
        FROM club_player_profile p JOIN usr_account u ON p.user_id=u.user_id
        LEFT JOIN club_member_binding b ON b.user_id=p.user_id AND b.club_id=p.club_id AND b.member_status='JOINED'
        JOIN usr_player_global_busy_state g ON g.user_id=p.user_id
        WHERE p.audit_status='APPROVED' AND u.account_status='ACTIVE' AND u.age_status='ADULT_VERIFIED'
         AND (#{id} IS NULL OR p.player_profile_id=#{id}) AND (#{game} IS NULL OR p.game=#{game})
         AND LOCATE(#{keyword},CONCAT_WS(' ',p.stage_nickname,p.specialty_badge,p.game))>0
        HAVING (#{status} IS NULL OR status=#{status})
        ORDER BY p.paid_order_count DESC,p.player_profile_id LIMIT #{size} OFFSET #{offset}
        """)
    List<Map<String,Object>> players(Long id,String game,String keyword,String status,int size,int offset);

    @Select("""
        SELECT stars,body,published_at publishedAt FROM player_review
        WHERE player_profile_id=#{id} AND published_at<=UTC_TIMESTAMP(3) ORDER BY published_at DESC LIMIT 10
        """)
    List<Map<String,Object>> reviews(long id);

    @Select("SELECT mime_type mime,content,scope,owner_user_id owner FROM media_file WHERE club_id=#{club} AND media_id=#{id}")
    Map<String,Object> media(long club,long id);
}
