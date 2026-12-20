package cn.cangshuo.delta;

import java.io.*;
import java.nio.file.*;
import jakarta.servlet.http.*;
import org.springframework.jdbc.core.JdbcTemplate;
import java.util.*;
import java.security.MessageDigest;
import javax.imageio.*;
import javax.sound.sampled.*;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import static cn.cangshuo.delta.Api.*;
import static cn.cangshuo.delta.Access.Scope.*;

@RestController
class MediaController {
    private final Db db;
    private final JdbcTemplate jdbc;
    @org.springframework.beans.factory.annotation.Value("${MEDIA_PUBLIC_DIR:}")
    private String directory;
    static final String PUBLIC="https://club.idcgov.cn/media/public/";
    private final Session s;
    private final StoreMapper mapper;
    private final Writes writes;
    private final SupportChat supportChat;
    MediaController(Db db,Session s,StoreMapper mapper,Writes writes,JdbcTemplate jdbc,SupportChat supportChat) {
        this.supportChat=supportChat;
        this.jdbc=jdbc;
        this.db=db; this.s=s; this.mapper=mapper; this.writes=writes;
    }

    static final int MAX_IMAGE_BYTES=5*1024*1024;
    record Asset(String mime,byte[] bytes,Integer voiceSec) {}
    static void requireImage(Db db,long club,long owner,Long id,String scope) {
        if(id!=null) db.one("""
            SELECT 1 FROM media_file WHERE club_id=? AND media_id=? AND owner_user_id=? AND scope=?
            AND mime_type IN ('image/jpeg','image/png') AND public_path IS NULL FOR SHARE
            """,club,id,owner,scope);
    }
    static Asset validate(MultipartFile file) {
        require(!file.isEmpty(),40000);
        try { return validate(file.getInputStream(),file.getContentType()); }
        catch(IOException e){ throw fail(40000); }
    }
    static Asset validate(InputStream source,String contentType) {
        try (var in=new BufferedInputStream(source);var out=new ByteArrayOutputStream()) {
            if ("audio/wav".equals(contentType)) {
                try(var audio=AudioSystem.getAudioInputStream(in)) {
                    var f=audio.getFormat();
                    require(f.getEncoding().equals(AudioFormat.Encoding.PCM_SIGNED) && f.getChannels()==1
                        && f.getSampleSizeInBits()==16 && f.getFrameRate()>=8000 && f.getFrameRate()<=48000
                        && audio.getFrameLength()>0 && audio.getFrameLength()<=f.getFrameRate()*9,40000);
                    AudioSystem.write(audio,AudioFileFormat.Type.WAVE,out);
                    require(out.size()>=audio.getFrameLength()*2+44,40000);
                    return new Asset("audio/wav",out.toByteArray(),(int)Math.ceil(audio.getFrameLength()/f.getFrameRate()));
                }
            }
            try(var input=new javax.imageio.stream.MemoryCacheImageInputStream(in)) {
                var readers=ImageIO.getImageReaders(input);
                require(readers.hasNext(),40000);
                var reader=readers.next();
                try {
                    String fmt=reader.getFormatName().toLowerCase(Locale.ROOT);
                    require(Set.of("png","jpeg").contains(fmt) && ("image/"+fmt).equals(contentType),40000);
                    reader.setInput(input);
                    require((long)reader.getWidth(0)*reader.getHeight(0)<=8_000_000,41300);
                    try(var encoded=new javax.imageio.stream.MemoryCacheImageOutputStream(out)) {
                        require(ImageIO.write(reader.read(0),fmt,encoded),40000);
                    }
                    require(out.size()<=MAX_IMAGE_BYTES,41300);
                    return new Asset("image/"+fmt,out.toByteArray(),null);
                } finally { reader.dispose(); }
            }
        } catch(IOException | UnsupportedAudioFileException e) { throw fail(40000); }
    }
    @PostMapping("/api/v1/media") @Access(value=MEMBER,write=true)
    Api<?> upload(@RequestPart MultipartFile file,@RequestParam(defaultValue="CHAT") String scope) throws Exception {
        if("AVATAR".equals(scope)) {
            require(Set.of("image/png","image/jpeg").contains(Objects.toString(file.getContentType(),"")),40000);
            return save(file,scope);
        }
        if("VOICE".equals(scope)) {
            require("audio/wav".equals(file.getContentType()),40000);
            return save(file,"STORE");
        }
        if("REVIEW".equals(scope)) require(Objects.toString(file.getContentType(),"").startsWith("image/"),40000);
        require(Set.of("CHAT","EVIDENCE","REVIEW").contains(scope),40000);
        return save(file,scope);
    }
    @PostMapping("/api/v1/player/media") @Access(value=BOOSTER,write=true)
    Api<?> progress(@RequestPart MultipartFile file) throws Exception {
        require(Objects.toString(file.getContentType(),"").startsWith("image/"),40000);
        return save(file,"EVIDENCE");
    }
    @PostMapping(value="/merchant-api/v1/media",params="scope=CHAT") @Access(value=MERCHANT,permission="cs.lock",write=true)
    Api<?> support(@RequestPart MultipartFile file) throws Exception {
        require(Set.of("image/png","image/jpeg").contains(Objects.toString(file.getContentType(),"")),40000);
        return save(file,"CHAT");
    }
    @PostMapping(value="/merchant-api/v1/media",params="scope=EVIDENCE") @Access(value=MERCHANT,permission="orders.read",write=true)
    Api<?> voucher(@RequestPart MultipartFile file) throws Exception { return save(file,"EVIDENCE"); }
    @PostMapping(value="/merchant-api/v1/media",params="!scope") @Access(value=MERCHANT,permission="catalog.write",write=true)
    Api<?> publish(@RequestPart MultipartFile file) throws Exception { return save(file,"STORE"); }
    private Api<?> save(MultipartFile file,String purpose) throws Exception {
        // Avatars use STORE for club reads, not for publishing to the static directory.
        String scope="AVATAR".equals(purpose)?"STORE":purpose;
        Asset asset=validate(file);
        byte[] hash=MessageDigest.getInstance("SHA-256").digest(asset.bytes());
        return writes.run(()->{
            if ("CHAT".equals(scope) && s.access().value()==MERCHANT) supportChat.lockStaff(s.club(),s.user());
            return s.club();
        },List.of(purpose,hash),()->{
            long id=Db.id();
            String digest=HexFormat.of().formatHex(hash);
            if("STORE".equals(scope) && s.access().value()==MERCHANT)
                require(db.find("""
                    SELECT 1 FROM plat_web_media_review WHERE club_id=? AND allowed=0
                      AND content_digest=UNHEX(?) LIMIT 1 FOR SHARE
                    """,s.club(),digest)==null,40302);
            String path=null;
            if(purpose.equals("STORE") && s.club()==1 && !directory.isBlank() &&
                db.find("SELECT 1 FROM club_tenant WHERE club_id=? AND is_official_demo=1",s.club())!=null) {
                path=digest+switch(asset.mime()) { case "image/png" -> ".png"; case "image/jpeg" -> ".jpg"; default -> ".wav"; };
                Path dir=Path.of(directory);
                try {
                    Path temp=Files.createTempFile(dir,".upload-",".part");
                    try {
                        Files.write(temp,asset.bytes());
                        Files.setPosixFilePermissions(temp,java.nio.file.attribute.PosixFilePermissions.fromString("rw-r--r--"));
                        Files.move(temp,dir.resolve(path),StandardCopyOption.ATOMIC_MOVE);
                    } finally { Files.deleteIfExists(temp); }
                } catch(IOException e) { throw fail(50300); }
            }
            db.update("""
                INSERT INTO media_file(club_id,media_id,owner_user_id,scope,mime_type,content,public_path,sha256,bytes_count,voice_sec)
                VALUES(?,?,?,?,?,?,?,?,?,?)
                """,s.club(),id,s.user(),scope,asset.mime(),path==null?asset.bytes():null,path,digest,asset.bytes().length,asset.voiceSec());
            if("STORE".equals(scope) && s.access().value()==MERCHANT && asset.mime().startsWith("image/"))
                db.update("INSERT INTO merchant_media_asset(club_id,media_id) VALUES(?,?)",s.club(),id);
            return Map.of("mediaId",id,"url",path==null?(s.access().value()==MERCHANT && !scope.equals("STORE")?"/merchant-api/v1":"/api/v1")+"/club/media/"+s.club()+"/"+id:PUBLIC+path,"mime",asset.mime(),"voiceSec",Objects.requireNonNullElse(asset.voiceSec(),0));
        });
    }
    @GetMapping("/merchant-api/v1/withdraws/{id}/evidence/{mediaId}") @Access(value=MERCHANT,permission="withdraw.approve")
    void withdrawalReceipt(@PathVariable long id,@PathVariable long mediaId,HttpServletRequest req,HttpServletResponse res) throws IOException {
        db.one("""
            SELECT 1 FROM fin_player_withdraw w JOIN media_file m
              ON m.club_id=w.club_id AND m.withdrawal_id=w.withdraw_id
            WHERE w.club_id=? AND w.withdraw_id=? AND w.player_user_id<>?
              AND w.payout_method='MANUAL' AND w.withdraw_status IN ('PENDING_AUDIT','MANUAL_CLAIMED')
              AND m.media_id=? AND m.scope='WITHDRAW_EVIDENCE' AND m.public_path IS NULL
              AND m.mime_type IN ('image/png','image/jpeg')
            """,s.club(),id,s.user(),mediaId);
        var asset=mapper.media(s.club(),mediaId);
        require(asset!=null && "WITHDRAW_EVIDENCE".equals(asset.get("scope")),40400);
        stream(s.club(),mediaId,asset,req,res);
    }
    @GetMapping("/merchant-api/v1/complaints/{id}/evidence") @Access(value=MERCHANT,permission="orders.read")
    void complaint(@PathVariable long id,HttpServletRequest req,HttpServletResponse res) throws IOException {
        evidence(id,false,req,res);
    }
    @GetMapping("/merchant-api/v1/demo/complaints/{id}/evidence") @Access(value=MERCHANT,permission="demo.read")
    void demoComplaint(@PathVariable long id,HttpServletRequest req,HttpServletResponse res) throws IOException {
        evidence(id,true,req,res);
    }
    private void evidence(long id,boolean demo,HttpServletRequest req,HttpServletResponse res) throws IOException {
        require(demo==(db.find("SELECT 1 FROM club_tenant WHERE club_id=? AND is_official_demo=1",s.club())!=null),40400);
        var row=db.one("SELECT evidence_media_id FROM "+(demo?"demo_complaint":"order_complaint")+
            " WHERE club_id=? AND order_id=? AND evidence_media_id IS NOT NULL",s.club(),id);
        long assetId=Db.num(row,"evidence_media_id");
        var asset=mapper.media(s.club(),assetId);
        require(asset!=null && "EVIDENCE".equals(asset.get("scope")),40400);
        stream(s.club(),assetId,asset,req,res);
    }
    @GetMapping("/merchant-api/v1/club/media/{club}/{id}") @Access(value=MERCHANT,permission="cs.lock")
    void staff(@PathVariable long club,@PathVariable long id,HttpServletRequest req,HttpServletResponse res) throws IOException {
        require(s.club()==club,40400);
        var image=supportChat.attachment(club,s.user(),id);
        res.setHeader("X-Content-Type-Options","nosniff");
        res.setHeader("Cache-Control","private, no-store");
        res.setContentType(image.mime());
        res.setContentLength(image.bytes().length);
        res.getOutputStream().write(image.bytes());
    }
    @GetMapping("/api/v1/club/media/{club}/{id}") @Access(STORE)
    void get(@PathVariable long club,@PathVariable long id,HttpServletRequest req,HttpServletResponse res) throws IOException {
        require(s.club()==club,40400);
        var asset=mapper.media(club,id);
        require(asset!=null && !"WITHDRAW_EVIDENCE".equals(asset.get("scope")),40400);
        if("STORE".equals(asset.get("scope")))PlatformCatalogMedia.permitted(db,club,id);
        if(asset.get("platformActor")!=null)
            require(PlatformCatalogMedia.released(db,club,id,s.client()),40400);
        boolean allowed="STORE".equals(asset.get("scope")) || Db.num(asset,"owner")==s.viewer();
        if("CHAT".equals(asset.get("scope")) && (!allowed || db.find(
            "SELECT 1 FROM chat_message WHERE club_id=? AND media_id=? LIMIT 1",club,id)!=null)) {
            allowed=db.find("""
                SELECT 1 FROM chat_message m JOIN chat_participant p USING(club_id,conversation_id)
                JOIN chat_conversation c USING(club_id,conversation_id)
                WHERE m.club_id=? AND m.media_id=? AND p.user_id=? AND p.left_at IS NULL
                AND m.message_id>p.visible_after_id AND (c.customer_id IS NULL OR c.customer_id=p.user_id)
                AND (%s) LIMIT 1
                """.formatted(OrderRooms.VISIBLE),club,id,s.viewer())!=null;
        }
        if(!allowed && "EVIDENCE".equals(asset.get("scope")) && s.viewer()>0) {
            allowed=db.find("""
                SELECT 1 FROM order_progress p JOIN trd_order o USING(club_id,order_id)
                WHERE p.club_id=? AND p.media_id=? AND o.customer_user_id=?
                UNION ALL SELECT 1 FROM demo_event e JOIN demo_order d USING(club_id,order_id)
                WHERE e.club_id=? AND e.media_id=? AND d.buyer=? LIMIT 1
                """,club,id,s.user(),club,id,s.user())!=null;
        }
        if(!allowed && "REVIEW".equals(asset.get("scope"))) {
            allowed=db.find("""
                SELECT 1 FROM player_review WHERE club_id=? AND published_at<=UTC_TIMESTAMP(3)
                AND JSON_CONTAINS(photos,JSON_ARRAY(?))
                UNION ALL SELECT 1 FROM demo_review WHERE club_id=? AND published_at<=UTC_TIMESTAMP(3)
                AND JSON_CONTAINS(photos,JSON_ARRAY(?)) LIMIT 1
                """,club,id,club,id)!=null;
        }
        require(allowed,40400);
        stream(club,id,asset,req,res);
    }
    private void stream(long club,long id,Map<String,Object> asset,HttpServletRequest req,HttpServletResponse res) throws IOException {
        res.setHeader("X-Content-Type-Options","nosniff");
        if(asset.get("path")!=null) { res.sendRedirect(PUBLIC+asset.get("path")); return; }
        String tag="\""+asset.get("digest")+"\"";
        res.setHeader("ETag",tag);
        res.setHeader("Cache-Control","STORE".equals(asset.get("scope"))?"private, no-cache, must-revalidate":"private, no-store");
        res.setHeader("Vary","Authorization, X-Club-Id");
        if(Arrays.stream(Objects.toString(req.getHeader("If-None-Match"),"").split(","))
            .map(String::trim).anyMatch(v->v.equals(tag)||v.equals("W/"+tag)||v.equals("*"))) {
            res.setStatus(304); return;
        }
        res.setContentType(asset.get("mime").toString());
        jdbc.query("SELECT content FROM media_file WHERE club_id=? AND media_id=?",rs->{
            try(var in=rs.getBinaryStream(1)){in.transferTo(res.getOutputStream());}
            catch(IOException ex){throw new UncheckedIOException(ex);}
        },club,id);
    }
}
