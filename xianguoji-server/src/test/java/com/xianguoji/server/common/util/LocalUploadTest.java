package com.xianguoji.server.common.util;

import com.xianguoji.server.common.exception.BizException;
import com.xianguoji.server.common.service.SecurityEventService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.util.ReflectionTestUtils;

import java.nio.file.Files;
import java.nio.file.Path;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;

class LocalUploadTest {
    @Test void storesValidatedImageInMountedDirectory(@TempDir Path base) throws Exception {
        OssService service = new OssService(null, null, mock(SecurityEventService.class));
        ReflectionTestUtils.setField(service, "localStorage", true);
        ReflectionTestUtils.setField(service, "uploadBaseDir", base.toString());
        ReflectionTestUtils.setField(service, "uploadDomain", "/static/");
        ReflectionTestUtils.setField(service, "maxSizeMb", 5);
        byte[] content = {(byte) 0x89, 0x50, 0x4e, 0x47, 13, 10, 26, 10};
        var file = new MockMultipartFile("file", "original.png", "image/png", content);
        String url = service.upload(file, "avatar", "png", "image/png");
        assertTrue(url.startsWith("/static/avatar/"));
        assertFalse(url.contains("original"));
        assertArrayEquals(content, Files.readAllBytes(base.resolve(url.substring("/static/".length()))));
        assertThrows(BizException.class, () -> service.upload(file, "avatar", "jpg", "image/jpeg"));
    }
}
