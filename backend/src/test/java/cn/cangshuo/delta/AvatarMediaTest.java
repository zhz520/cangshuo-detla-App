package cn.cangshuo.delta;

import java.net.http.*;
import java.nio.file.*;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import static org.junit.jupiter.api.Assertions.*;

class AvatarMediaTest extends HttpSuite {
    @TempDir static Path publicDir;
    @DynamicPropertySource static void mediaDirectory(DynamicPropertyRegistry config) {
        config.add("MEDIA_PUBLIC_DIR",()->publicDir.toString());
    }

    @Test void demoAvatarStaysInClubMediaWithStaticPublishingEnabled() throws Exception {
        var owner=login("7281946");
        byte[] png=(byte[])db.one("SELECT content FROM media_file WHERE club_id=1 AND media_id=11").get("content");
        var upload=request(owner,"/api/v1/media?scope=AVATAR").header("Idempotency-Key",key())
            .header("Content-Type","multipart/form-data; boundary=avatar")
            .POST(HttpRequest.BodyPublishers.concat(
                HttpRequest.BodyPublishers.ofString("--avatar\r\nContent-Disposition: form-data; name=\"file\"; filename=\"me.png\"\r\nContent-Type: image/png\r\n\r\n"),
                HttpRequest.BodyPublishers.ofByteArray(png),
                HttpRequest.BodyPublishers.ofString("\r\n--avatar--\r\n"))).build();
        var response=http.send(upload,HttpResponse.BodyHandlers.ofString());
        assertEquals(200,response.statusCode(),response.body());
        var data=json.readTree(response.body()).required("data");
        long id=data.required("mediaId").asLong();
        String path="/api/v1/club/media/1/"+id;
        assertEquals(path,data.required("url").asText());
        var replay=http.send(upload,HttpResponse.BodyHandlers.ofString());
        assertEquals(data,json.readTree(replay.body()).required("data"));
        try(var files=Files.list(publicDir)){assertTrue(files.findAny().isEmpty());}
        var stored=db.one("""
            SELECT content FROM media_file WHERE club_id=1 AND media_id=? AND owner_user_id=101
              AND scope='STORE' AND public_path IS NULL AND media_url=?
            """,id,path);
        var profile=Map.of("nickname","星星","avatarMediaId",id);
        call(login("6942803"),"PUT","/api/v1/profile",profile,key(),40400);
        call(owner,"PUT","/api/v1/profile",profile,key(),200);
        assertEquals(path,get(owner,"/api/v1/profile").required("avatarUrl").asText());
        var read=http.send(request(owner,path).build(),HttpResponse.BodyHandlers.ofByteArray());
        assertEquals(200,read.statusCode());
        assertEquals("image/png",read.headers().firstValue("Content-Type").orElseThrow());
        assertArrayEquals((byte[])stored.get("content"),read.body());
        call(login("3902785"),"GET",path,null,null,40400);
    }
}
