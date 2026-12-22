package com.xianguoji.server.common.config;

import com.xianguoji.server.module.staff.entity.Staff;
import com.xianguoji.server.module.staff.mapper.StaffMapper;
import org.junit.jupiter.api.Test;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.test.util.ReflectionTestUtils;

import static org.mockito.Mockito.*;

class DataInitializerTest {
    private final StaffMapper mapper = mock(StaffMapper.class);
    private final DataInitializer initializer = new DataInitializer(mapper);

    @Test void existingAccountRemainsUntouched() {
        ReflectionTestUtils.setField(initializer, "configuredPassword", "test-only");
        when(mapper.selectOne(any())).thenReturn(new Staff());
        initializer.run();
        verify(mapper).selectOne(any());
        verifyNoMoreInteractions(mapper);
    }

    @Test void requiresExplicitInitialPassword() {
        initializer.run();
        verify(mapper, never()).insert(any(Staff.class));
        ReflectionTestUtils.setField(initializer, "configuredPassword", "test-only");
        initializer.run();
        verify(mapper).insert(argThat((Staff staff) -> new BCryptPasswordEncoder()
                .matches("test-only", staff.getPasswordHash())));
    }
}
