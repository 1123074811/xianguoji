package com.xianguoji.server.module.buyer;

import com.xianguoji.server.common.exception.BizException;
import com.xianguoji.server.common.result.ResultCode;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.util.UUID;

@Service
@RequiredArgsConstructor
public class BuyerSessions {
    private final JdbcTemplate db;

    public String open(long uid,int hours) {
        String id=UUID.randomUUID().toString();
        String ua=RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes a
                ? String.valueOf(a.getRequest().getHeader("User-Agent")) : "";
        String label=ua.contains("MicroMessenger")?"微信":ua.contains("Android")?"Android":
                ua.contains("iPhone")?"iPhone":ua.contains("Windows")?"Windows":"其他终端";
        db.update("DELETE FROM buyer_session WHERE user_id=? AND expires_at<=NOW()",uid);
        db.update("INSERT INTO buyer_session(device,user_id,label,expires_at) VALUES(?,?,?,DATE_ADD(NOW(),INTERVAL ? HOUR))",
                id,uid,label,hours);
        return id;
    }

    public void require(Long uid,String device) {
        if(device==null || uid==null || db.queryForObject("""
            SELECT COUNT(*) FROM buyer_session d JOIN `user` u ON d.user_id=u.id
            WHERE d.device=? AND d.user_id=? AND d.expires_at>NOW() AND u.status=1
            """,Integer.class,device,uid)!=1)throw new BizException(ResultCode.TOKEN_INVALID);
    }

    public void end(long uid,String device) {
        db.update("DELETE FROM buyer_session WHERE device=? AND user_id=?",device,uid);
    }
}
