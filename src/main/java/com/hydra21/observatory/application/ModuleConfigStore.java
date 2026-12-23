package com.hydra21.observatory.application;

import com.hydra21.observatory.domain.OrchestrationModels;

/**
 * Porta de persistência local da configuração dos módulos externos.
 */
public interface ModuleConfigStore {

    OrchestrationModels.ModulesConfig load();

    void save(OrchestrationModels.ModulesConfig config);
}
