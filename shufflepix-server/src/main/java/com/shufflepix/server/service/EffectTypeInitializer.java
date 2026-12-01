package com.shufflepix.server.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.shufflepix.common.image.PixelEffect;
import com.shufflepix.common.image.PixelEffects;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
public class EffectTypeInitializer implements ApplicationRunner {
    private final JdbcClient jdbc;
    private final ObjectMapper json;

    public EffectTypeInitializer(JdbcClient jdbc, ObjectMapper json) {
        this.jdbc = jdbc;
        this.json = json;
    }

    @Override
    @Transactional(rollbackFor = JsonProcessingException.class)
    public void run(ApplicationArguments args) throws JsonProcessingException {
        for (PixelEffect effect : PixelEffects.registered()) {
            jdbc.sql("""
                    INSERT INTO effect_types (code, name, default_parameters)
                    VALUES (:code, :name, CAST(:parameters AS jsonb))
                    ON CONFLICT (code) DO NOTHING
                    """)
                    .param("code", effect.code())
                    .param("name", effect.name())
                    .param("parameters", json.writeValueAsString(effect.defaultParameters()))
                    .update();
        }
    }
}
