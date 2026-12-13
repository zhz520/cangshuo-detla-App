package cn.cangshuo.delta;

import java.io.*;
import java.net.*;
import java.nio.file.*;
import java.sql.*;
import java.util.*;
import java.util.concurrent.TimeUnit;
import org.springframework.test.context.DynamicPropertyRegistry;

/** 每个测试进程使用空白、仅回环可见的真实 MySQL 实例。绝不读取业务数据库配置。 */
final class LocalMysql {
    static final String PASSWORD=UUID.randomUUID().toString();
    static final Path HOME=Path.of(System.getenv().getOrDefault("MYSQL_HOME","D:/mysql/mysql-8.4.4-winx64"));
    static final Path TEMP=Path.of("D:/CodexData/temp/delta-app-java");
    static final String URL=start();

    static void configure(DynamicPropertyRegistry r) {
        // 每次创建 Spring 上下文时只在本进程验证过的回环实例中新建独立空库。
        // 不清表、不复用其他类的账号/门店，所有临时库随既有实例的 shutdown hook 一起清理。
        if(process==null || !process.isAlive()) throw new IllegalStateException("Isolated MySQL is not running");
        String name="delta_"+UUID.randomUUID().toString().replace("-","")+"_test";
        try(var c=DriverManager.getConnection(URL,"root",PASSWORD); var st=c.createStatement()) {
            st.execute("CREATE DATABASE "+name+" CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci");
        } catch(SQLException e) { throw new IllegalStateException("Cannot create isolated test schema",e); }
        String testUrl=URL.replace("/delta_test?","/"+name+"?");
        if(URL.equals(testUrl)) throw new IllegalStateException("Unexpected test URL");
        r.add("spring.datasource.url",()->testUrl);
        r.add("spring.datasource.username",()->"root");
        r.add("spring.datasource.password",()->PASSWORD);
        r.add("delta.seed-password",()->PASSWORD);
        r.add("delta.local-pay",()->"true");
        String secret=UUID.randomUUID().toString();
        r.add("delta.jwt-key",()->secret);
    }
    private static String start() {
        try {
            Files.createDirectories(TEMP);
            var folder=Files.createTempDirectory(TEMP,"isolated-mysql-");
            var bootstrap=folder.resolve("init.sql");
            var server=HOME.resolve("bin/mysqld.exe");
            var log=folder.resolve("mysql.log");
            List<String> base=List.of(server.toString(),"--no-defaults","--basedir="+HOME,
                "--datadir="+folder.resolve("data"),"--tmpdir="+folder,"--console");
            var init=new ArrayList<>(base);
            init.add("--initialize-insecure");
            var p=new ProcessBuilder(init).redirectErrorStream(true).redirectOutput(log.toFile()).start();
            Runtime.getRuntime().addShutdownHook(new Thread(()->cleanup(folder)));
            if(!p.waitFor(80,TimeUnit.SECONDS) || p.exitValue()!=0) throw new IOException("MySQL initialization failed");
            int port;
            try(var socket=new ServerSocket(0,1,InetAddress.getByName("127.0.0.1"))) { port=socket.getLocalPort(); }
            Files.writeString(bootstrap,"ALTER USER 'root'@'localhost' IDENTIFIED BY '"+PASSWORD+"';\nCREATE DATABASE delta_test CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci;\n");
            var args=new ArrayList<>(base);
            args.addAll(List.of("--bind-address=127.0.0.1","--mysqlx=0","--port="+port,
                "--skip-log-bin","--init-file="+bootstrap,"--secure-file-priv=NULL"));
            process=new ProcessBuilder(args).redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.appendTo(log.toFile())).start();
            String url="jdbc:mysql://127.0.0.1:"+port+"/delta_test?sslMode=REQUIRED&connectionTimeZone=UTC&connectTimeout=2000";
            for(int i=0;i<100 && process.isAlive();i++) {
                try(var c=DriverManager.getConnection(url,"root",PASSWORD);var st=c.createStatement();
                    var rs=st.executeQuery("SELECT @@datadir,@@version")) {
                    rs.next();
                    if(!Files.isSameFile(Path.of(rs.getString(1)),folder.resolve("data"))) throw new IOException("Wrong instance");
                    System.out.println("Isolated MySQL "+rs.getString(2)+" on "+port);
                    Files.delete(bootstrap);
                    return url;
                } catch(SQLException e) { Thread.sleep(250); }
            }
            throw new IOException("MySQL start failed");
        } catch(Exception e) { throw new IllegalStateException(e); }
    }

    private static Process process;
    private static void cleanup(Path dir) {
        try {
            if(process!=null && process.isAlive()) {
                try(var c=DriverManager.getConnection(URL,"root",PASSWORD);var st=c.createStatement()) {
                    st.execute("SHUTDOWN");
                } catch(Exception ignored) { }
                if(!process.waitFor(15,TimeUnit.SECONDS)) process.destroyForcibly().waitFor();
            }
            if(!dir.toRealPath().getParent().equals(TEMP.toRealPath()) || !dir.getFileName().toString().startsWith("isolated-mysql-"))
                throw new IOException("Unexpected test path");
            try(var files=Files.walk(dir)) {
                for(var f:files.sorted(Comparator.reverseOrder()).toList()) Files.delete(f);
            }
        } catch(Exception e) { throw new IllegalStateException(e); }
    }
}
