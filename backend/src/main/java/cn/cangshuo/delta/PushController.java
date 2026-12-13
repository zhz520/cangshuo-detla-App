package cn.cangshuo.delta;

import java.util.*;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.web.bind.annotation.*;
import static cn.cangshuo.delta.Access.Scope.*;
import static cn.cangshuo.delta.Api.*;
import static cn.cangshuo.delta.Db.*;

import com.fasterxml.jackson.databind.ObjectMapper;

@RestController
class PushController {
    private final Session s;
    private final Db db;
    private final Writes writes;
    private final ObjectMapper json;
    PushController(Session s,Db db,Writes writes,ObjectMapper json){this.s=s;this.db=db;this.writes=writes;this.json=json;}

    static final String TIME="([01][0-9]|2[0-3]):[0-5][0-9]";
    enum Alert { VOICE_TTS, SOUND_VIBRATE, SILENT_BANNER, OFF }
    record Pref(boolean enabled,boolean dnd,@NotNull @Pattern(regexp=TIME) String start,
        @NotNull @Pattern(regexp=TIME) String end,boolean voice,@PositiveOrZero long minCents,
        @NotNull @Size(max=50) List<@NotBlank @Size(max=64) String> games,boolean critical,
        @NotNull @Size(max=50) Map<@NotBlank @Size(max=32) String,@NotNull Alert> categories) {}
    private Api<?> read(String role) throws Exception {
        var result=db.find("""
            SELECT master_push_enabled enabled,dnd_enabled dnd,dnd_start_time startTime,dnd_end_time endTime,
             player_voice_enabled voice,player_min_amount_cents minCents,player_listen_games_json games,
             manager_off_duty_critical critical,category_settings_json categories
            FROM usr_push_preference WHERE club_id=? AND user_id=? AND role_scope=?
            """,s.club(),s.user(),role);
        if(result==null) return ok(new Pref(true,false,"23:00","09:00",true,0,List.of(),false,Map.of()));
        result.put("start",result.remove("startTime"));
        result.put("end",result.remove("endTime"));
        for(var k:List.of("games","categories")) result.put(k,json.readTree(result.get(k).toString()));
        return ok(result);
    }
    private Api<?> save(String role,Pref v) throws Exception {
        var games=json.writeValueAsString(v.games());
        var settings=json.writeValueAsString(v.categories());
        return writes.run(v,()->{
            db.update("""
                INSERT INTO usr_push_preference(club_id,user_id,role_scope,master_push_enabled,dnd_enabled,
                  dnd_start_time,dnd_end_time,player_voice_enabled,player_min_amount_cents,player_listen_games_json,
                  manager_off_duty_critical,category_settings_json) VALUES(?,?,?,?,?,?,?,?,?,?,?,?) AS n
                ON DUPLICATE KEY UPDATE master_push_enabled=n.master_push_enabled,dnd_enabled=n.dnd_enabled,
                  dnd_start_time=n.dnd_start_time,dnd_end_time=n.dnd_end_time,player_voice_enabled=n.player_voice_enabled,
                  player_min_amount_cents=n.player_min_amount_cents,player_listen_games_json=n.player_listen_games_json,
                  manager_off_duty_critical=n.manager_off_duty_critical,category_settings_json=n.category_settings_json
                """,s.club(),s.user(),role,v.enabled(),v.dnd(),v.start(),v.end(),v.voice(),v.minCents(),games,v.critical(),settings);
            if(!v.enabled()) db.update("""
                UPDATE push_device SET revoked_at=UTC_TIMESTAMP(3),registration_cipher=NULL
                 WHERE club_id=? AND user_id=? AND role_scope=? AND revoked_at IS NULL
                """,s.club(),s.user(),role);
            return v;
        });
    }
    @GetMapping("/api/v1/push-preferences") @Access(MEMBER)
    Api<?> player() throws Exception{return read("PLAYER");}
    @PutMapping("/api/v1/push-preferences") @Access(value=MEMBER,write=true)
    Api<?> player(@Valid @RequestBody Pref body)throws Exception{return save("PLAYER",body);}
    @GetMapping("/api/v1/player/push-preferences") @Access(BOOSTER)
    Api<?> booster() throws Exception{return read("BOOSTER");}
    @PutMapping("/api/v1/player/push-preferences") @Access(value=BOOSTER,write=true)
    Api<?> booster(@Valid @RequestBody Pref body)throws Exception{return save("BOOSTER",body);}
    @GetMapping("/merchant-api/v1/push-preferences") @Access(value=MERCHANT,permission="staff.duty")
    Api<?> staff() throws Exception{return read("MERCHANT");}
    @PutMapping("/merchant-api/v1/push-preferences") @Access(value=MERCHANT,permission="staff.duty",write=true)
    Api<?> staff(@Valid @RequestBody Pref body)throws Exception{return save("MERCHANT",body);}
}
