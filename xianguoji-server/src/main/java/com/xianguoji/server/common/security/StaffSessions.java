package com.xianguoji.server.common.security;

import com.xianguoji.server.common.exception.BizException;
import com.xianguoji.server.common.result.ResultCode;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

/** One login shares a revocable device ID across access, renewal, refresh and WebSocket. */
@Service
@RequiredArgsConstructor
public class StaffSessions {
    private final JdbcTemplate db;

    @Transactional
    public String open(long sid, int hours, String passwordHash, String role) {
        // Never update a stale copy of a staff record after checking the password.
        var matches = db.queryForList("""
            SELECT id FROM staff WHERE id=? AND status=1 AND BINARY password_hash=? AND role=? FOR UPDATE
            """, Long.class, sid, passwordHash, role);
        if (matches.isEmpty()) throw new BizException(ResultCode.TOKEN_INVALID);
        db.update("UPDATE staff SET last_login_at=NOW() WHERE id=?", sid);
        db.update("DELETE FROM staff_session WHERE staff_id=? AND expires_at<=NOW()", sid);
        String device = UUID.randomUUID().toString();
        db.update("INSERT INTO staff_session(device,staff_id,expires_at) VALUES(?,?,DATE_ADD(NOW(),INTERVAL ? HOUR))",
                device, sid, hours);
        return device;
    }

    public boolean active(Long sid, String device, String role) {
        return sid != null && device != null && role != null && db.queryForObject("""
            SELECT COUNT(*) FROM staff_session d JOIN staff s ON d.staff_id=s.id
            WHERE d.device=? AND d.staff_id=? AND d.expires_at>NOW() AND s.status=1 AND s.role=?
            """, Integer.class, device, sid, role) == 1;
    }

    public void end(long sid, String device) {
        db.update("DELETE FROM staff_session WHERE staff_id=? AND device=?", sid, device);
    }

    public int endOthers(long sid, String current) {
        return db.update("DELETE FROM staff_session WHERE staff_id=? AND device<>? AND expires_at>NOW()", sid, current);
    }

    public void endAll(long sid) {
        db.update("DELETE FROM staff_session WHERE staff_id=?", sid);
    }
}
