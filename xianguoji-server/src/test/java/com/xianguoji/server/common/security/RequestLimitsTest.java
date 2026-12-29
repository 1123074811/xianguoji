package com.xianguoji.server.common.security;

import com.xianguoji.server.common.util.IpUtil;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import java.nio.charset.StandardCharsets;
import static org.junit.jupiter.api.Assertions.*;

class RequestLimitsTest {
    int check(String value) throws Exception {
        var request=new MockHttpServletRequest();
        request.setContent(value.getBytes(StandardCharsets.UTF_8));
        return new XssHttpServletRequestWrapper(request).prepare();
    }
    @Test void structuralLimits() throws Exception {
        assertEquals(0,check("{\"name\":\"O'Neil\"}"));
        assertEquals(400,check("{\"count\":1,\"count\":2}"));
        assertEquals(400,check("[] []"));
        assertEquals(400,check("[".repeat(34)+"0"+"]".repeat(34)));
        assertEquals(400,check("["+"1,".repeat(500)+"1]"));
        assertEquals(413,check(" ".repeat(524289)));
    }
    @Test void richDescriptionPreservesFormattingOnly() {
        var result=RichTextSanitizer.clean("&lt;p&gt;鲜果&lt;/p&gt;<strong style='color:red'>现摘</strong><form>备注</form>");
        assertEquals("<p>鲜果</p><strong>现摘</strong>备注",result);
    }
    @Test void servletAddressIsAuthoritative() {
        var request=new MockHttpServletRequest();
        request.setRemoteAddr("192.0.2.1");
        request.addHeader("X-Forwarded-For","192.0.2.20");
        assertEquals("192.0.2.1",IpUtil.getClientIp(request));
    }
}
