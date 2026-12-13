package cn.cangshuo.delta;

import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class MerchantWorkbenchTest extends HttpSuite {
    static final String M="/merchant-api/v1/";

    @Test void leastPrivilegeInvitesAndBatchIsolation(){
        var owner=login("3902785").merchant(2);
        var operator=login("5371692").merchant(2);
        assertEquals(7,get(owner,M+"dashboard").path("days").size());
        assertTrue(get(owner,M+"finance").has("account"));
        call(operator,"GET",M+"finance",null,null,40302);
        call(operator,"GET",M+"players",null,null,40302);
        call(owner.merchant(3),"GET",M+"dashboard",null,null,40302);
        var code=Map.of("code","招"+key().substring(0,8),"target","BOOSTER","channel","招募","active",true,"maxUses",3);
        var k=key();
        var result=call(owner,"POST",M+"invite-codes",code,k,200);
        assertEquals(result.get("codeId"),call(owner,"POST",M+"invite-codes",code,k,200).get("codeId"));
        call(GUEST.at(0),"POST","/api/v1/clubs/resolve-invite",Map.of("inviteCode",code.get("code")),key(),40400);
        call(owner,"DELETE",M+"invite-codes/"+result.get("codeId").asText(),null,key(),200);
        long before=db.number("SELECT COUNT(*) FROM product WHERE club_id=2");
        call(owner,"POST",M+"products/batch",Map.of("operation","COPY","productIds",List.of(211,311)),key(),40400);
        assertEquals(before,db.number("SELECT COUNT(*) FROM product WHERE club_id=2"));
        var copy=post(owner,M+"products/batch",Map.of("operation","COPY","productIds",List.of(211))).at("/copies/0").asLong();
        assertEquals(0,db.number("""
            SELECT COUNT(*) FROM product_sku s JOIN sku_admission a USING(club_id,sku_id)
            WHERE s.club_id=2 AND s.product_id=?
            """,copy));
        post(owner,M+"products/batch",Map.of("operation","DELETE","productIds",List.of(copy)));
        call(owner,"POST",M+"products/batch",Map.of("operation","ON","productIds",List.of(copy)),key(),40400);
    }

    @Test void roleEditsCannotClimbAboveTheLockedActorOrChangeAnOwner(){
        var owner=login("3902785").merchant(2);
        var operator=login("5371692").merchant(2);
        var low=Map.of("name","客服管理","permissions",List.of("staff.read","rbac.manage"));
        long rid=post(owner,M+"rbac/roles",low).get("roleId").asLong();
        try {
            call(owner,"PUT",M+"staff/202/roles",Map.of("roleIds",List.of(rid)),key(),200);
            call(operator,"POST",M+"rbac/roles",Map.of("name","越权","permissions",List.of("finance.read")),key(),40302);
            call(operator,"PUT",M+"rbac/roles/303",low,key(),40302);
            call(operator,"PUT",M+"staff/201/roles",Map.of("roleIds",List.of(rid)),key(),40400);
            call(owner,"PUT",M+"staff/202/roles",Map.of("roleIds",List.of(303)),key(),40302);
        } finally {
            call(owner,"PUT",M+"staff/202/roles",Map.of("roleIds",List.of(302)),key(),200);
        }
        call(operator,"POST",M+"rbac/roles",low,key(),40302);
    }

    @Test void demoReplacementQueueUsesOnlyDemoRolesAndBarsCurrentAndPriorWorkers(){
        for(long uid:List.of(97301L,97302L,97303L)){
            db.update("""
                INSERT INTO usr_account(user_id,boss_short_id,age_status,password_hash,last_active_club_id)
                SELECT ?,?,'ADULT_VERIFIED',password_hash,1 FROM usr_account WHERE user_id=107
                """,uid,"855"+uid);
            db.update("INSERT INTO club_staff(staff_id,club_id,user_id,staff_name) VALUES(?,1,?,'体验审核')",uid,uid);
        }
        db.update("""
            INSERT INTO club_role(role_id,club_id,role_code,role_name,permissions_json,push_event_scopes_json)
            VALUES(97301,1,'DEMO_REVIEW_CASE','体验裁决',JSON_ARRAY('demo.read','demo.approve'),JSON_ARRAY())
            """);
        db.update("INSERT INTO club_staff_role_rel(club_id,staff_id,role_id) VALUES(1,97301,97301),(1,97302,97301),(1,97303,97301)");
        db.update("""
            INSERT INTO club_player_profile(player_profile_id,club_id,user_id,stage_nickname,avatar_media_id,game,price_cents,audit_status)
            VALUES(97302,1,97302,'接力乙',11,'峡谷',990,'APPROVED'),(97303,1,97303,'接力甲',11,'峡谷',990,'APPROVED')
            """);
        db.update("INSERT INTO usr_player_global_busy_state(user_id,active_serving_count,serving_club_id) VALUES(97302,1,1),(97303,0,0)");
        long oid=Db.id();
        db.update("""
            INSERT INTO demo_order(club_id,order_id,buyer,worker,sku_id,quantity,addons,title,sku_name,urgent,amount_cents,status,paid_at)
            VALUES(1,?,105,97302,1101,1,JSON_ARRAY(),'体验','单局',0,990,'SERVING',UTC_TIMESTAMP(3))
            """,oid);
        db.update("""
            INSERT INTO player_team(club_id,order_id,demo_id,leader_id,pool_bps,capacity,status)
            VALUES(1,?,?,97302,6000,1,'ACTIVE')
            """,oid,oid);
        db.update("""
            INSERT INTO player_team_member(club_id,order_id,player_profile_id,user_id,share_bps,status)
            VALUES(1,?,97302,97302,4000,'SERVING'),(1,?,97303,97303,2000,'REPLACED')
            """,oid,oid);
        var manager=login("85597301").merchant(1);
        var current=login("85597302").merchant(1);
        var prior=login("85597303").merchant(1);
        String queue=M+"demo/replacements";
        call(manager,"GET",M+"replacements",null,null,40302);
        for(boolean approve:List.of(false,true)){
            long request=Db.id();
            db.update("""
                INSERT INTO player_replacement(club_id,order_id,request_id,requester_user_id,kind,reason)
                VALUES(1,?,?,105,'CUSTOMER','换人')
                """,oid,request);
            assertTrue(get(manager,queue).toString().contains(Long.toString(request)));
            var body=Map.of("approve",approve,"reason","核实沟通记录");
            String url=queue+"/"+request+"/review";
            call(current,"POST",url,body,key(),40302);
            call(prior,"POST",url,body,key(),40302);
            assertEquals(approve?"APPROVED":"REJECTED",post(manager,url,body).get("status").asText());
        }
        assertEquals(1,db.number("SELECT COUNT(*) FROM demo_order WHERE club_id=1 AND order_id=? AND status='WAIT_GRAB' AND worker IS NULL",oid));
        assertEquals(0,db.number("SELECT COUNT(*) FROM fin_action WHERE club_id=1 AND order_id=?",oid));
        db.update("UPDATE demo_order SET status='CANCELLED' WHERE club_id=1 AND order_id=?",oid);
    }

    @org.springframework.beans.factory.annotation.Autowired BoosterWallet wallet;
    @org.springframework.beans.factory.annotation.Autowired org.springframework.transaction.support.TransactionTemplate tx;
    private void revokeDuringClaim(User finance,long id) throws Exception {
        var locked=new java.util.concurrent.CountDownLatch(1);
        var resume=new java.util.concurrent.CountDownLatch(1);
        var seconds=java.util.concurrent.TimeUnit.SECONDS;
        try(var pool=java.util.concurrent.Executors.newFixedThreadPool(2)) {
            var revoke=pool.submit(()->tx.executeWithoutResult(ignored->{
                db.one("SELECT 1 FROM club_tenant WHERE club_id=2 FOR UPDATE");
                db.update("UPDATE club_role SET permissions_json=JSON_ARRAY() WHERE club_id=2 AND role_id=97304");
                locked.countDown();
                try { assertTrue(resume.await(20,seconds)); }
                catch(InterruptedException e){Thread.currentThread().interrupt();throw new AssertionError(e);}
            }));
            try {
                assertTrue(locked.await(5,seconds));
                var attempt=pool.submit(()->call(finance,"POST",M+"withdraws/"+id+"/claim",null,key(),40302));
                // A short, separate transaction sees SKIP LOCKED only once the
                // request has passed its HTTP permission check and locked this actor.
                long deadline=System.nanoTime()+seconds.toNanos(10);
                boolean entered=false;
                while(!attempt.isDone() && System.nanoTime()<deadline) {
                    if(Boolean.TRUE.equals(tx.execute(ignored->db.find(
                        "SELECT 1 FROM usr_account WHERE user_id=97304 FOR UPDATE SKIP LOCKED")==null))) {
                        entered=true;break;
                    }
                    Thread.sleep(15);
                }
                assertTrue(entered);
                resume.countDown();
                revoke.get(5,seconds);
                attempt.get(10,seconds);
                assertEquals(1,db.number("""
                    SELECT COUNT(*) FROM fin_player_withdraw WHERE club_id=2 AND withdraw_id=?
                      AND withdraw_status='PENDING_AUDIT' AND manual_claim_staff_id IS NULL
                    """,id));
            } finally { resume.countDown(); }
        } finally {
            db.update("UPDATE club_role SET permissions_json=JSON_ARRAY('withdraw.approve') WHERE club_id=2 AND role_id=97304");
        }
    }
    private long manualRequest(User player,long user,long profile) {
        db.update("UPDATE usr_account SET real_name_cipher=?,verified_wechat_cipher=? WHERE user_id=?",
            wallet.seal("identity:"+user,"测试实名"),wallet.seal("wechat:"+user,"fixture"+user),user);
        call(player,"PUT","/api/v1/player/payee",Map.of("name","测试实名","account","fixture"+user),key(),200);
        db.update("UPDATE club_player_profile SET withdrawable_cents=1 WHERE club_id=2 AND player_profile_id=?",profile);
        return post(player,"/api/v1/player/withdrawals",Map.of("amountCents",1,"method","MANUAL")).get("withdrawId").asLong();
    }
    private User concurrentClaim(String path,User first,User second) throws Exception {
        var start=new java.util.concurrent.CyclicBarrier(2);
        try(var pool=java.util.concurrent.Executors.newFixedThreadPool(2)) {
            var actions=new ArrayList<java.util.concurrent.Callable<Integer>>();
            for(var actor:List.of(first,second)) actions.add(()->{
                var req=request(actor,path).header("Idempotency-Key",key()).timeout(java.time.Duration.ofSeconds(15))
                    .POST(java.net.http.HttpRequest.BodyPublishers.noBody()).build();
                start.await(5,java.util.concurrent.TimeUnit.SECONDS);
                return json.readTree(http.send(req,java.net.http.HttpResponse.BodyHandlers.ofString()).body()).get("code").asInt();
            });
            var attempts=pool.invokeAll(actions,24,java.util.concurrent.TimeUnit.SECONDS);
            var codes=List.of(attempts.getFirst().get(),attempts.getLast().get());
            assertEquals(List.of(200,40907),codes.stream().sorted().toList());
            return codes.getFirst()==200?first:second;
        }
    }

    @Test void financeOnlyEvidenceIsPrivateAndBoundToOneManualWithdrawal() throws Exception {
        db.update("""
            INSERT INTO usr_account(user_id,boss_short_id,age_status,password_hash,last_active_club_id)
            SELECT 97304,'85597304','ADULT_VERIFIED',password_hash,2 FROM usr_account WHERE user_id=107
            """);
        db.update("INSERT INTO club_staff(staff_id,club_id,user_id,staff_name) VALUES(97304,2,97304,'财务')");
        db.update("""
            INSERT INTO club_role(role_id,club_id,role_code,role_name,permissions_json,push_event_scopes_json)
            VALUES(97304,2,'VOUCHER_ONLY','提现审核',JSON_ARRAY('withdraw.approve'),JSON_ARRAY())
            """);
        db.update("INSERT INTO club_staff_role_rel(club_id,staff_id,role_id) VALUES(2,97304,97304)");
        var finance=login("85597304").merchant(2);
        call(finance,"GET",M+"orders",null,null,40302);
        var verifier=login("3902785").merchant(2);
        User recipient=login("5371692").booster(2),other=login("2598374").booster(2);
        long a=manualRequest(recipient,104,210),b=manualRequest(other,106,220);
        String claim=M+"withdraws/"+a+"/claim",claimKey=key();
        revokeDuringClaim(finance,a);
        db.update("""
            INSERT INTO player_earning(club_id,order_id,player_profile_id,rate_bps,earned_cents,recovery_due_cents)
            VALUES(2,502,210,6000,50,1)
            """);
        call(finance,"POST",claim,null,key(),40906);
        db.update("UPDATE player_earning SET recovery_due_cents=0 WHERE club_id=2 AND player_profile_id=210 AND order_id=502");
        for(int i=0;i<2;i++)assertEquals("MANUAL_CLAIMED",call(finance,"POST",claim,null,claimKey,200).get("status").asText());
        assertEquals(1,db.number("SELECT COUNT(*) FROM merchant_audit WHERE club_id=2 AND target_id=? AND action='MANUAL_CLAIM'",a));
        assertEquals(1,db.number("""
            SELECT COUNT(*) FROM fin_player_withdraw WHERE club_id=2 AND withdraw_id=? AND manual_claim_staff_id=97304
                AND manual_claimed_at IS NOT NULL AND manual_payee_hint='****e104'
            """,a));
        call(verifier,"POST",claim,null,key(),40907);
        call(verifier,"POST",M+"withdraws/"+a+"/approve",Map.of("approve",false),key(),40907);
        var secondOwner=concurrentClaim(M+"withdraws/"+b+"/claim",finance,verifier);
        var out=new java.io.ByteArrayOutputStream();
        out.write("--boundary\r\nContent-Disposition: form-data; name=\"file\"; filename=\"p.png\"\r\nContent-Type: image/png\r\n\r\n".getBytes());
        out.write((byte[])db.one("SELECT content FROM media_file WHERE club_id=2 AND media_id=21").get("content"));
        out.write("\r\n--boundary--\r\n".getBytes());
        var wrong=http.send(request(verifier,M+"withdraws/"+a+"/evidence").header("Idempotency-Key",key())
            .header("Content-Type","multipart/form-data; boundary=boundary")
            .POST(java.net.http.HttpRequest.BodyPublishers.ofByteArray(out.toByteArray())).build(),
            java.net.http.HttpResponse.BodyHandlers.ofString());
        assertEquals(40302,json.readTree(wrong.body()).path("code").asInt());
        var response=http.send(request(finance,M+"withdraws/"+a+"/evidence").header("Idempotency-Key",key())
            .header("Content-Type","multipart/form-data; boundary=boundary")
            .POST(java.net.http.HttpRequest.BodyPublishers.ofByteArray(out.toByteArray())).build(),
            java.net.http.HttpResponse.BodyHandlers.ofString());
        assertEquals(200,response.statusCode(),response.body());
        long media=json.readTree(response.body()).at("/data/mediaId").asLong();
        assertEquals(1,db.number("""
            SELECT COUNT(*) FROM media_file WHERE club_id=2 AND media_id=? AND withdrawal_id=? AND owner_user_id=97304
              AND scope='WITHDRAW_EVIDENCE' AND public_path IS NULL
            """,media,a));
        var voucher=Map.of("mediaId",media,"reason","已核验");
        call(finance,"POST",M+"withdraws/"+b+"/manual-voucher",voucher,key(),40400);
        String view=M+"withdraws/"+a+"/evidence/"+media;
        var preview=http.send(request(verifier,view).GET().build(),java.net.http.HttpResponse.BodyHandlers.ofByteArray());
        assertEquals(200,preview.statusCode());
        assertTrue(preview.headers().firstValue("Cache-Control").orElseThrow().contains("no-store"));
        assertArrayEquals((byte[])db.one("SELECT content FROM media_file WHERE club_id=2 AND media_id=?",media).get("content"),preview.body());
        call(verifier.merchant(3),"GET",view,null,null,40302);
        call(verifier,"GET",M+"withdraws/"+b+"/evidence/"+media,null,null,40400);
        call(verifier.at(2),"GET","/api/v1/club/media/2/"+media,null,null,40400);
        for(var actor:List.of(finance,verifier)) {
            var list=get(actor,M+"withdraws");
            var item=list.findParents("withdrawId").stream().filter(x->x.get("withdrawId").asLong()==a).findFirst().orElseThrow();
            assertEquals(media,item.get("evidenceId").asLong());
            assertEquals(actor==verifier,item.get("canVerify").asBoolean());
        }
        String verify=M+"withdraws/"+a+"/manual-voucher";
        call(finance,"POST",verify,voucher,key(),40302);
        call(verifier,"POST",M+"withdraws/"+a+"/approve",Map.of("approve",false),key(),40907);
        var duplicate=http.send(request(secondOwner,M+"withdraws/"+b+"/evidence").header("Idempotency-Key",key())
            .header("Content-Type","multipart/form-data; boundary=boundary")
            .POST(java.net.http.HttpRequest.BodyPublishers.ofByteArray(out.toByteArray())).build(),
            java.net.http.HttpResponse.BodyHandlers.ofString());
        assertEquals(40907,json.readTree(duplicate.body()).path("code").asInt());
        call(verifier,"POST",verify,Map.of("mediaId",1.5,"reason","核验"),key(),40000);
        // A later order dispute must not prevent reconciliation of an existing paid receipt.
        db.update("UPDATE player_earning SET recovery_due_cents=1 WHERE club_id=2 AND player_profile_id=210 AND order_id=502");
        String verifyKey=key();
        for(int i=0;i<2;i++)assertEquals("MANUAL_PAID",call(verifier,"POST",verify,voucher,verifyKey,200).get("status").asText());
        call(verifier,"GET",view,null,null,40400);
        assertTrue(get(recipient,"/api/v1/player/withdraws/"+a+"/voucher").path("image").asText().length()>0);
        call(other,"GET","/api/v1/player/withdraws/"+a+"/voucher",null,null,40400);
        assertEquals(1,db.number("SELECT recovery_due_cents FROM player_earning WHERE club_id=2 AND player_profile_id=210 AND order_id=502"));
        assertEquals(1,db.number("SELECT frozen_withdraw_cents FROM club_player_profile WHERE club_id=2 AND player_profile_id=220"));
        assertEquals(0,db.number("SELECT frozen_withdraw_cents FROM club_player_profile WHERE club_id=2 AND player_profile_id=210"));
    }

    @Test void externalPromoterMenuIsSelfOnlyAndFailsClosed(){
        var owner=login("3902785").at(2);
        var other=login("5371692").at(2);
        String bootstrap="/api/v1/bootstrap";
        assertFalse(get(GUEST.at(0),bootstrap).has("externalPromoter"));
        assertFalse(get(owner,bootstrap).get("externalPromoter").asBoolean());
        String code="P"+key().substring(0,8).toUpperCase(Locale.ROOT);
        long pid=Db.id();
        db.update("""
            INSERT INTO plat_promoter(promoter_id,user_id,linked_club_id,entity_type,entity_name,tax_id_or_idcard_hash,
                level_id,promo_code_display,promo_code_norm,promoter_status)
            VALUES(?,102,0,'ENTERPRISE','测试',SHA2('test',256),1,?,?,'PENDING_AUDIT')
            """,pid,code,code);
        try {
            assertFalse(get(owner,bootstrap).get("externalPromoter").asBoolean());
            db.update("UPDATE plat_promoter SET promoter_status='ACTIVE' WHERE promoter_id=?",pid);
            var data=get(owner,bootstrap);
            assertTrue(data.get("externalPromoter").isBoolean());
            assertTrue(data.get("externalPromoter").asBoolean());
            assertFalse(data.has("promoterId"));
            assertFalse(get(other,bootstrap).get("externalPromoter").asBoolean());
            String player="/api/v1/promoter/dashboard";
            String merchant=M+"promoter/dashboard";
            assertEquals(pid,get(owner,player).path("promoterId").asLong());
            call(owner.merchant(2),"GET",merchant,null,null,40302);
            db.update("UPDATE plat_promoter SET linked_club_id=2 WHERE promoter_id=?",pid);
            assertFalse(get(owner,bootstrap).get("externalPromoter").asBoolean());
            call(owner,"GET",player,null,null,40302);
            assertEquals(pid,get(owner.merchant(2),merchant).path("promoterId").asLong());
            call(other.merchant(2),"GET",merchant,null,null,40302);
            call(owner.merchant(3),"GET",merchant,null,null,40302);
        } finally {
            db.update("DELETE FROM plat_promoter WHERE promoter_id=?",pid);
        }
    }

    @Test void noVoucherAfterUnknownAndNoSelfReferral(){
        var owner=login("3902785").merchant(2);
        long wid=Db.id();
        db.update("""
            INSERT INTO fin_player_withdraw(withdraw_id,club_id,withdraw_no,player_profile_id,player_user_id,
               apply_amount_cents,payee_channel,payee_real_name_cipher,payee_account_cipher,payout_method,withdraw_status)
            SELECT ?,club_id,?,player_profile_id,user_id,100,'WECHAT','','','AUTO','UNKNOWN'
            FROM club_player_profile WHERE club_id=2 AND player_profile_id=210
            """,wid,"W"+wid);
        try {
            call(owner,"POST",M+"withdraws/"+wid+"/manual-voucher",Map.of("mediaId",21,"reason","test"),key(),40907);
            assertEquals(1,db.number("SELECT COUNT(*) FROM fin_player_withdraw WHERE club_id=2 AND withdraw_id=? AND withdraw_status='UNKNOWN'",wid));
        } finally {
            db.update("DELETE FROM fin_player_withdraw WHERE club_id=2 AND withdraw_id=?",wid);
        }
        String code="P"+key().substring(0,8).toUpperCase(Locale.ROOT);
        long pid=Db.id();
        db.update("""
            INSERT INTO plat_promoter(promoter_id,user_id,linked_club_id,entity_type,entity_name,tax_id_or_idcard_hash,
                level_id,promo_code_display,promo_code_norm,promoter_status)
            VALUES(?,102,2,'ENTERPRISE','测试',SHA2('test',256),1,?,?,'ACTIVE')
            """,pid,code,code);
        try {
            call(owner,"POST",M+"promoter/bind",Map.of("code",code),key(),40904);
            call(owner,"POST",M+"promoter/convert-to-rebate",Map.of("sourceClubId",3,"acknowledged",true,"amountCents",1),key(),40400);
            assertEquals(0,db.number("SELECT COUNT(*) FROM merchant_promo_request WHERE promoter_id=?",pid));
        } finally {
            db.update("DELETE FROM plat_promoter WHERE promoter_id=?",pid);
        }
    }
}
