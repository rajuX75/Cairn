package com.cairn.inference.service;

import com.cairn.inference.service.IInferenceCallback;

interface IInferenceService {
    void registerCallback(IInferenceCallback callback);
    void unregisterCallback(IInferenceCallback callback);
    void loadModel(
        String modelPath,
        in String[] shardPaths,
        int contextLength,
        int threads,
        boolean useMmap,
        int gpuLayers,
        int kvCacheOrdinal
    );
    void generate(
        String prompt,
        int maxTokens,
        float temperature,
        float topP,
        int topK,
        float repeatPenalty,
        in String[] stopSequences,
        boolean reuseKvPrefix
    );
    void stopGeneration();
    void unloadModel();
    void setIdleTimeoutMinutes(int minutes);
    String getBackendInfo();
}
