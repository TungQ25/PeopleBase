package com.peoplebase.api.auth.config;

import com.peoplebase.api.auth.service.AccountService;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

@Component
@RequiredArgsConstructor
public class AdminBootstrap implements ApplicationRunner {
    private final AdminBootstrapProperties properties;
    private final AccountService accounts;

    @Override
    public void run(ApplicationArguments args) {
        boolean name = StringUtils.hasText(properties.username());
        boolean password = StringUtils.hasText(properties.password());
        if (name != password) throw new IllegalStateException("Configure both SYSTEM_OWNER bootstrap credentials.");
        if (name) accounts.createBootstrapOwner(properties.username(), properties.password());
    }
}
