package cn.cangshuo.delta;

import java.time.*;
import java.util.*;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;
import static cn.cangshuo.delta.Api.*;
import static cn.cangshuo.delta.Db.*;

/** Closed-day, tenant-bound sample. Never send chat text, contacts or evidence outside MySQL. */
@Service
class DailySignals {
    private final Db db;
    DailySignals(Db db){this.db=db;}

    // Only application-owned, compile-time categories appear here. Never interpolate Web input.
    static final String CLASSIFY=new TreeMap<>(LabPrivacyPlan.TERMS).entrySet().stream()
        .map(e->"WHEN REGEXP_LIKE(REGEXP_REPLACE(m.body,'[^一-龥]',''),'"+e.getValue()+"') THEN '"+e.getKey()+"' ")
        .collect(Collectors.joining("","CASE ","ELSE 'OTHER' END"));
    static final String TEXT="""
        m.body IS NOT NULL AND m.body NOT IN ('','[消息已清除]') AND m.product_id IS NULL
        AND m.order_id IS NULL AND m.media_id IS NULL AND u.account_status='ACTIVE'
        """;
    static void validate(long club,LocalDate date) {
        require(club>0 && date!=null && date.getYear()>=2000 && !date.isAfter(FinanceReports.yesterday()),40000);
    }
    @Transactional(isolation=Isolation.SERIALIZABLE)
    public int sample(long club,LocalDate date) {
        validate(club,date);
        db.one("SELECT 1 FROM club_tenant WHERE club_id=? FOR SHARE",club);
        var before=db.find("SELECT sampled FROM plat_chat_scan WHERE club_id=? AND business_day=? FOR UPDATE",club,date);
        if(before!=null)return Math.toIntExact(num(before,"sampled"));
        int total=0;
        for(int i=0;i<8;i++) {
            var start=date.atStartOfDay().minusHours(8).plusHours(3L*i);
            var rows=db.list("""
                SELECT m.conversation_id,m.message_id,%s category
                FROM chat_message m JOIN usr_account u ON u.user_id=m.sender_id
                WHERE m.club_id=? AND m.sent_at>=? AND m.sent_at<? AND %s
                ORDER BY m.sent_at,m.conversation_id,m.message_id LIMIT 32
                """.formatted(CLASSIFY,TEXT),club,start,start.plusHours(3));
            total+=rows.size();
            for(var row:rows)if(!"OTHER".equals(row.get("category")))db.update("""
                INSERT INTO plat_chat_signal(club_id,business_day,signal_id,conversation_id,message_id,category)
                VALUES(?,?,?,?,?,?)
                """,club,date,id(),row.get("conversation_id"),row.get("message_id"),row.get("category"));
        }
        db.update("INSERT INTO plat_chat_scan(club_id,business_day,sampled) VALUES(?,?,?)",club,date,total);
        return total;
    }
}
