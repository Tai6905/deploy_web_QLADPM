package com.modernshopflow.catalog.web;

import com.modernshopflow.catalog.api.*;
import com.shopflow.backend.service.AccountService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

/** US-16 profile metadata with session-owned identity and canonical names/passwords. */
@RestController
public class UserProfileController {
    private final AccountService accounts;
    private final JdbcTemplate jdbc;
    public UserProfileController(AccountService accounts,JdbcTemplate jdbc) {this.accounts=accounts;this.jdbc=jdbc;}
    private long own(Authentication auth,Long requested) {
        long id=accounts.requireUser(auth).getId();
        if(requested!=null && requested!=id) throw new AccessDeniedException("Cannot access another profile");
        return id;
    }
    @GetMapping({"/users/{userId}/profile","/api/account/extended-profile"})
    public UserProfileResponse get(Authentication auth,@PathVariable(required=false) Long userId) {
        long id=own(auth,userId);var core=accounts.profile(auth);
        var extra=jdbc.query("SELECT date_of_birth,avatar_url,updated_at FROM user_profiles WHERE user_id=?",
            (rs,row)->new UserProfileResponse(id,core.email(),core.displayName(),core.phone(),
                rs.getObject("date_of_birth",LocalDate.class),rs.getString("avatar_url"),rs.getObject("updated_at",OffsetDateTime.class)),id);
        return extra.isEmpty()?new UserProfileResponse(id,core.email(),core.displayName(),core.phone(),null,null,core.createdAt()):extra.getFirst();
    }
    @PatchMapping({"/users/{userId}/profile","/api/account/extended-profile"})
    @Transactional
    public UserProfileResponse update(Authentication auth,@PathVariable(required=false) Long userId,@Valid @RequestBody UserProfileUpdateRequest input) {
        long id=own(auth,userId);var current=get(auth,id);
        String name=input.displayName()==null?current.displayName():input.displayName().trim();
        if(name.isBlank()) throw new IllegalArgumentException("Display name is required");
        LocalDate birth=current.dateOfBirth();
        if(input.dateOfBirth()!=null) {
            try {birth=input.dateOfBirth().isBlank()?null:LocalDate.parse(input.dateOfBirth());}
            catch(java.time.DateTimeException error){throw new IllegalArgumentException("Invalid date of birth");}
            if(birth!=null && birth.isAfter(LocalDate.now(java.time.ZoneId.of("Asia/Ho_Chi_Minh")))) throw new IllegalArgumentException("Birth date cannot be in the future");
        }
        String avatar=input.avatarUrl()==null?current.avatarUrl():input.avatarUrl().trim();
        if(avatar!=null && !avatar.isEmpty()) requireSafeUrl(avatar);
        accounts.updateProfile(auth,name,input.phone()==null?current.phone():input.phone());
        jdbc.queryForObject("SELECT id FROM users WHERE id=? FOR UPDATE",Long.class,id);
        if(jdbc.update("UPDATE user_profiles SET date_of_birth=?,avatar_url=?,updated_at=CURRENT_TIMESTAMP WHERE user_id=?",birth,avatar,id)==0)
            jdbc.update("INSERT INTO user_profiles(user_id,date_of_birth,avatar_url) VALUES(?,?,?)",id,birth,avatar);
        return get(auth,id);
    }
    public static void requireSafeUrl(String value) {
        if(value==null || value.length()>500) throw new IllegalArgumentException("Invalid media URL");
        java.net.URI uri;
        try {uri=java.net.URI.create(value);} catch(IllegalArgumentException e){throw new IllegalArgumentException("Invalid media URL");}
        if(!"https".equalsIgnoreCase(uri.getScheme()) || uri.getHost()==null || uri.getUserInfo()!=null)
            throw new IllegalArgumentException("Media URL must use HTTPS");
    }
    @PostMapping("/users/{userId}/change-password")
    @ResponseStatus(org.springframework.http.HttpStatus.NO_CONTENT)
    @Transactional
    public void password(Authentication auth,@PathVariable long userId,@Valid @RequestBody ChangePasswordRequest input,HttpServletRequest request) {
        long id=own(auth,userId);
        if(!input.passwordsMatch()) throw new IllegalArgumentException("Password confirmation does not match");
        accounts.changePassword(auth,input.currentPassword(),input.newPassword());
        String agent=request.getHeader("User-Agent");
        jdbc.update("INSERT INTO password_change_log(user_id,ip_address,user_agent) VALUES(?,?,?)",id,request.getRemoteAddr(),agent==null?null:agent.substring(0,Math.min(500,agent.length())));
    }
}
