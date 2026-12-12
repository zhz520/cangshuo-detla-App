package cn.cangshuo.delta;

import java.util.Set;
import net.sf.jsqlparser.expression.*;
import com.baomidou.mybatisplus.extension.plugins.*;
import com.baomidou.mybatisplus.extension.plugins.handler.TenantLineHandler;
import com.baomidou.mybatisplus.extension.plugins.inner.TenantLineInnerInterceptor;
import org.springframework.context.annotation.*;

@Configuration
class Tenancy {
    @Bean MybatisPlusInterceptor tenantInterceptor(Session session) {
        var plugin=new MybatisPlusInterceptor();
        plugin.addInnerInterceptor(new TenantLineInnerInterceptor(new TenantLineHandler() {
            public Expression getTenantId() { return new LongValue(session.club()); }
            public String getTenantIdColumn() { return "club_id"; }
            public boolean ignoreTable(String table) {
                return Set.of("usr_account","plat_system_config","usr_player_global_busy_state",
                    "plat_promoter","plat_promoter_level").contains(table);
            }
        }));
        return plugin;
    }
}
