package com.xianguoji.server.common.config;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.xianguoji.server.module.staff.entity.Staff;
import com.xianguoji.server.module.staff.mapper.StaffMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.CommandLineRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * 初始管理员账号初始化。
 *
 * <p>仅在 admin 账号不存在时创建，<b>绝不修改已有账号的密码</b>。
 * 只在显式配置 {@code ADMIN_INIT_PASSWORD} 时初始化。
 * 生产环境通过 {@code xianguoji.init-admin.enabled=false} 关闭该行为。
 */
@Slf4j
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(prefix = "xianguoji.init-admin", name = "enabled", havingValue = "true", matchIfMissing = true)
public class DataInitializer implements CommandLineRunner {

    private static final String ADMIN_USERNAME = "admin";
    private final StaffMapper staffMapper;
    private final BCryptPasswordEncoder passwordEncoder = new BCryptPasswordEncoder(10);

    @Value("${ADMIN_INIT_PASSWORD:}")
    private String configuredPassword;

    @Override
    public void run(String... args) {
        initAdminAccount();
    }

    private void initAdminAccount() {
        Staff existing = staffMapper.selectOne(
                new LambdaQueryWrapper<Staff>().eq(Staff::getUsername, ADMIN_USERNAME));
        if (existing != null) {
            log.info("admin 账号已存在（id={}），跳过初始化，保留现有密码", existing.getId());
            return;
        }

        if (configuredPassword == null || configuredPassword.isBlank()) {
            log.info("未配置 ADMIN_INIT_PASSWORD，跳过管理员初始化");
            return;
        }

        Staff admin = new Staff();
        admin.setUsername(ADMIN_USERNAME);
        admin.setPasswordHash(passwordEncoder.encode(configuredPassword));
        admin.setName("超级管理员");
        admin.setPhone("13800000000");
        admin.setRole("owner");
        admin.setPermissions(List.of("*"));
        admin.setStatus(1);
        staffMapper.insert(admin);

        log.info("已创建初始管理员账号，请在首次登录后修改密码");
    }
}
