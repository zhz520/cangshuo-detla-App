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
    MediaController(Db db,Session s,StoreMapper mapper,Writes writes,JdbcTemplate jdbc) {
        this.jdbc=jdbc;
        this.db=db; this.s=s; this.mapper=mapper; this.writes=writes;
    }

    record Asset(String mime,byte[] bytes) {}
    static Asset validate(MultipartFile file) {
        require(!file.isEmpty(),40000);
        try (var in=new BufferedInputStream(file.getInputStream());var out=new ByteArrayOutputStream()) {
            if ("audio/wav".equals(file.getContentType())) {
                try(var audio=AudioSystem.getAudioInputStream(in)) {
                    var f=audio.getFormat();
                    require(f.getEncoding().equals(AudioFormat.Encoding.PCM_SIGNED) && f.getChannels()==1
                        && f.getSampleSizeInBits()==16 && f.getFrameRate()>=8000 && f.getFrameRate()<=48000
                        && audio.getFrameLength()>0 && audio.getFrameLength()<=f.getFrameRate()*9,40000);
                    AudioSystem.write(audio,AudioFileFormat.Type.WAVE,out);
                    require(out.size()>=audio.getFrameLength()*2+44,40000);
                    return new Asset("audio/wav",out.toByteArray());
                }
            }
            try(var input=new javax.imageio.stream.MemoryCacheImageInputStream(in)) {
                var readers=ImageIO.getImageReaders(input);
                require(readers.hasNext(),40000);
                var reader=readers.next();
                try {
                    String fmt=reader.getFormatName().toLowerCase(Locale.ROOT);
                    require(Set.of("png","jpeg").contains(fmt) && ("image/"+fmt).equals(file.getContentType()),40000);
                    reader.setInput(input);
                    require((long)reader.getWidth(0)*reader.getHeight(0)<=8_000_000,41300);
                    try(var encoded=new javax.imageio.stream.MemoryCacheImageOutputStream(out)) {
                        require(ImageIO.write(reader.read(0),fmt,encoded),40000);
                    }
                    require(out.size()<=5*1024*1024,41300);
                    return new Asset("image/"+fmt,out.toByteArray());
                } finally { reader.dispose(); }
            }
        } catch(IOException | UnsupportedAudioFileException e) { throw fail(40000); }
    }
    @PostMapping("/api/v1/media") @Access(value=MEMBER,write=true)
    Api<?> upload(@RequestPart MultipartFile file,@RequestParam(defaultValue="CHAT") String scope) throws Exception {
        if("AVATAR".equals(scope)) {
            require(Set.of("image/png","image/jpeg").contains(Objects.toString(file.getContentType(),"")),40000);
            return save(file,"STORE");
        }
        require(Set.of("CHAT","EVIDENCE").contains(scope),40000);
        return save(file,scope);
    }
    @PostMapping("/merchant-api/v1/media") @Access(value=MERCHANT,permission="catalog.write",write=true)
    Api<?> publish(@RequestPart MultipartFile file) throws Exception { return save(file,"STORE"); }
    private Api<?> save(MultipartFile file,String scope) throws Exception {
        Asset asset=validate(file);
        byte[] hash=MessageDigest.getInstance("SHA-256").digest(asset.bytes());
        return writes.run(List.of(scope,hash),()->{
            long id=Db.id();
            String digest=HexFormat.of().formatHex(hash);
            String path=null;
            if(scope.equals("STORE") && s.club()==1 && !directory.isBlank() &&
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
                INSERT INTO media_file(club_id,media_id,owner_user_id,scope,mime_type,content,public_path,sha256,bytes_count)
                VALUES(?,?,?,?,?,?,?,?,?)
                """,s.club(),id,s.user(),scope,asset.mime(),path==null?asset.bytes():null,path,digest,asset.bytes().length);
            return Map.of("mediaId",id,"url",path==null?"/api/v1/club/media/"+s.club()+"/"+id:PUBLIC+path,"mime",asset.mime());
        });
    }
    @GetMapping("/api/v1/club/media/{club}/{id}") @Access(STORE)
    void get(@PathVariable long club,@PathVariable long id,HttpServletRequest req,HttpServletResponse res) throws IOException {
        require(s.club()==club,40400);
        var asset=mapper.media(club,id);
        require(asset!=null,40400);
        boolean allowed="STORE".equals(asset.get("scope")) || Db.num(asset,"owner")==s.viewer();
        if(!allowed && "CHAT".equals(asset.get("scope"))) {
            allowed=db.find("""
                SELECT 1 FROM chat_message m JOIN chat_participant p USING(club_id,conversation_id)
                WHERE m.club_id=? AND m.media_id=? AND p.user_id=? AND p.left_at IS NULL LIMIT 1
                """,club,id,s.viewer())!=null;
        }
        require(allowed,40400);
        res.setHeader("X-Content-Type-Options","nosniff");
        if(asset.get("path")!=null) { res.sendRedirect(PUBLIC+asset.get("path")); return; }
        String tag="\""+asset.get("digest")+"\"";
        res.setHeader("ETag",tag);
        res.setHeader("Cache-Control","private, no-cache, must-revalidate");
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
