package com.thiru.wealthlens.identity.auth.service;

import com.thiru.wealthlens.identity.auth.entity.UserDetail;
import java.util.Arrays;
import java.util.Collection;
import java.util.stream.Collectors;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.userdetails.UserDetails;

public class UserDetailsImpl implements UserDetails {

    private static final String DEFAULT_ROLE_PREFIX = "ROLE_";

    private final String email;
    private final String password;
    private final Collection<GrantedAuthority> authorities;

    public UserDetailsImpl(UserDetail user) {
        this.email = user.getEmail();
        this.password = user.getPassword();
        this.authorities = Arrays.stream(user.getRoles().split(",")).map(this::grantedAuthority).collect(Collectors.toList());
    }

    @Override
    public Collection<? extends GrantedAuthority> getAuthorities() {
        return this.authorities;
    }

    @Override
    public String getPassword() {
        return this.password;
    }

    @Override
    public String getUsername() {
        return this.email;
    }

    @Override
    public boolean isAccountNonExpired() {
        return true;
    }

    @Override
    public boolean isAccountNonLocked() {
        return true;
    }

    @Override
    public boolean isCredentialsNonExpired() {
        return true;
    }

    @Override
    public boolean isEnabled() {
        return true;
    }

    private GrantedAuthority grantedAuthority(String role) {
        return new SimpleGrantedAuthority(DEFAULT_ROLE_PREFIX + role);
    }
}
