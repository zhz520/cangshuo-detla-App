package cn.cangshuo.delta;

import java.util.*;
import org.apache.ibatis.annotations.*;

// club_id 由 TenantLineInnerInterceptor 注入；全局身份和忙碌行只返回可展示字段。
@Mapper
interface StoreMapper {
    @Select("SELECT club_id clubId,club_name clubName,company_name company,license_type licenseType,unified_credit_code creditCode,notice_text notice,profile_text profileText,logo_media_id logoMediaId,rating_score rating,is_official_demo official FROM club_tenant WHERE club_status='ACTIVE'")
    Map<String,Object> shop();

    // A left or blocked binding is never equivalent to no binding, including in the public demo.
    String PUBLIC_PROFILE_JOINS="""
        JOIN usr_account u ON p.user_id=u.user_id
        JOIN club_tenant t ON t.club_id=p.club_id
        LEFT JOIN club_member_binding b ON b.user_id=p.user_id AND b.club_id=p.club_id
        """;
    String PUBLIC_PROFILE="""
        p.audit_status='APPROVED' AND u.account_status='ACTIVE' AND u.age_status='ADULT_VERIFIED'
        AND t.club_status='ACTIVE' AND (b.member_status='JOINED' OR (t.is_official_demo=1 AND b.user_id IS NULL))
        """;
    String VISIBLE_BY_ID="SELECT 1 FROM club_player_profile p "+PUBLIC_PROFILE_JOINS+
        " WHERE p.club_id=? AND p.player_profile_id=? AND "+PUBLIC_PROFILE;

    @Select("""
        SELECT p.player_profile_id playerId,p.stage_nickname name,p.game,p.price_cents priceCents,
          p.title_badge title,p.catalog_album album,p.designation_bps designationBps,u.boss_short_id bossShortId,
          COALESCE(b.pretty_id,0) prettyId,p.rating_avg rating,p.paid_order_count orderCount,p.specialty_badge specialty,p.honor_slogan bio,
          CONCAT('/api/v1/club/media/',p.club_id,'/',p.avatar_media_id) avatarUrl,
          CASE WHEN p.live_voice_revision IS NOT NULL
               THEN CONCAT('/api/v1/club/players/',p.player_profile_id,'/voice/',p.live_voice_revision)
               ELSE CONCAT('/api/v1/club/media/',p.club_id,'/',p.voice_media_id) END voiceUrl,p.voice_duration_sec voiceSec,
          CASE WHEN g.active_serving_count>0 THEN 'BUSY' WHEN p.work_duty_status='ON_DUTY' THEN 'IDLE' ELSE 'OFF_DUTY' END status
        FROM club_player_profile p
        """+PUBLIC_PROFILE_JOINS+" JOIN usr_player_global_busy_state g ON g.user_id=p.user_id WHERE "+PUBLIC_PROFILE+"""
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

    @Select("SELECT mime_type mime,COALESCE(sha256,SHA2(content,256)) digest,public_path path,scope,owner_user_id owner,platform_actor platformActor FROM media_file WHERE club_id=#{club} AND media_id=#{id}")
    Map<String,Object> media(long club,long id);
}
