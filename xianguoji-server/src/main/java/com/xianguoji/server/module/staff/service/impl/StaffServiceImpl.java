package com.xianguoji.server.module.staff.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.xianguoji.server.common.exception.BizException;
import com.xianguoji.server.common.result.PageVO;
import com.xianguoji.server.common.result.ResultCode;
import com.xianguoji.server.module.staff.dto.StaffAddDto;
import com.xianguoji.server.module.staff.dto.StaffUpdDto;
import com.xianguoji.server.module.staff.entity.Staff;
import com.xianguoji.server.module.staff.mapper.StaffMapper;
import com.xianguoji.server.module.staff.service.StaffService;
import com.xianguoji.server.module.staff.vo.StaffVO;
import lombok.RequiredArgsConstructor;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.List;

@Service
@RequiredArgsConstructor
public class StaffServiceImpl implements StaffService {

    private final com.xianguoji.server.common.security.StaffSessions staffSessions;
    private final StaffMapper staffMapper;
    private final BCryptPasswordEncoder passwordEncoder = new BCryptPasswordEncoder(10);

    @Override
    public PageVO<StaffVO> staffPage(Integer page, Integer size) {
        Page<Staff> p = staffMapper.selectPage(new Page<>(page, size),
                new LambdaQueryWrapper<Staff>().orderByDesc(Staff::getCreatedAt));
        List<StaffVO> voList = p.getRecords().stream().map(this::toVO).toList();
        return new PageVO<>(p.getTotal(), voList, page, size);
    }

    @Override
    @org.springframework.transaction.annotation.Transactional
    public void addStaff(StaffAddDto dto) {
        validatePassword(dto.getPassword());
        authorize(null,dto.getRole());
        Staff existing = staffMapper.selectOne(
                new LambdaQueryWrapper<Staff>().eq(Staff::getUsername, dto.getUsername()));
        if (existing != null) throw new BizException(ResultCode.CONFLICT, "账号已存在");

        Staff staff = new Staff();
        staff.setUsername(dto.getUsername());
        staff.setPasswordHash(passwordEncoder.encode(dto.getPassword()));
        staff.setName(dto.getName());
        staff.setPhone(dto.getPhone());
        staff.setAvatar(dto.getAvatar());
        staff.setRole(dto.getRole());
        staff.setPermissions(dto.getPermissions());
        staff.setStatus(1);
        staffMapper.insert(staff);
    }

    @Override
    @org.springframework.transaction.annotation.Transactional
    public void updateStaff(Long id, StaffUpdDto dto) {
        Staff staff = staffMapper.selectById(id);
        if (staff == null) throw new BizException(ResultCode.NOT_FOUND);
        authorize(staff,dto.getRole());
        if (dto.getName() != null) staff.setName(dto.getName());
        if (dto.getPhone() != null) staff.setPhone(dto.getPhone());
        if (dto.getAvatar() != null) staff.setAvatar(dto.getAvatar());
        if (dto.getRole() != null) staff.setRole(dto.getRole());
        if (dto.getPermissions() != null) staff.setPermissions(dto.getPermissions());
        if (dto.getStatus() != null) staff.setStatus(dto.getStatus());
        staffMapper.updateById(staff);
        if (dto.getStatus()!=null || dto.getPermissions()!=null || dto.getRole()!=null)
            staffSessions.endAll(id);
    }

    @Override
    @org.springframework.transaction.annotation.Transactional
    public void deleteStaff(Long id) {
        Staff target=staffMapper.selectById(id);
        if (target==null) throw new BizException(ResultCode.NOT_FOUND);
        authorize(target,null);
        staffMapper.deleteById(id);
        staffSessions.endAll(id);
    }

    @Override
    @org.springframework.transaction.annotation.Transactional
    public void resetPassword(Long id, String newPassword) {
        Staff staff = staffMapper.selectById(id);
        if (staff == null) throw new BizException(ResultCode.NOT_FOUND);
        authorize(staff,null);
        validatePassword(newPassword);
        staff.setPasswordHash(passwordEncoder.encode(newPassword));
        staff.setPasswordChangedAt(LocalDateTime.now().withNano(0));
        staffMapper.updateById(staff);
        staffSessions.endAll(staff.getId());
    }

    @Override
    @org.springframework.transaction.annotation.Transactional
    public void changeSelfPassword(Long sid, String oldPassword, String newPassword) {
        Staff staff = staffMapper.selectById(sid);
        if (staff == null) throw new BizException(ResultCode.NOT_FOUND);
        if (oldPassword==null || oldPassword.length()>128 || !passwordEncoder.matches(oldPassword, staff.getPasswordHash())) {
            throw new BizException(ResultCode.BIZ_ERROR, "原密码不正确");
        }
        validatePassword(newPassword);
        staff.setPasswordHash(passwordEncoder.encode(newPassword));
        staff.setPasswordChangedAt(LocalDateTime.now().withNano(0));
        staffMapper.updateById(staff);
        staffSessions.endAll(staff.getId());
    }

    private static void authorize(Staff target,String role) {
        var actor=com.xianguoji.server.common.security.LoginContext.get();
        if (actor==null || (target!=null && (target.getId().equals(actor.getSid()) || "owner".equals(target.getRole()))))
            throw new BizException(ResultCode.ACCESS_DENIED,"请通过个人设置修改自己的密码，店主账号不可代管");
        if (role!=null && !java.util.Set.of("admin","packer","courier","finance").contains(role))
            throw new BizException(ResultCode.PARAM_ERROR,"请选择有效员工角色");
        if (!"owner".equals(actor.getStaffRole()) &&
                ("admin".equals(role) || target!=null && "admin".equals(target.getRole())))
            throw new BizException(ResultCode.ACCESS_DENIED);
    }

    private static void validatePassword(String value) {
        if (value==null || value.length()<8 || value.length()>32 || !value.matches(".*[A-Z].*")
                || !value.matches(".*[a-z].*") || !value.matches(".*[0-9].*"))
            throw new BizException(ResultCode.PARAM_ERROR,"密码需8至32位并包含大小写字母和数字");
    }

    private StaffVO toVO(Staff s) {
        return StaffVO.builder()
                .id(s.getId()).username(s.getUsername()).name(s.getName())
                .phone(s.getPhone()).avatar(s.getAvatar()).role(s.getRole())
                .permissions(s.getPermissions()).status(s.getStatus())
                .lastLoginAt(s.getLastLoginAt()).createdAt(s.getCreatedAt())
                .build();
    }
}
