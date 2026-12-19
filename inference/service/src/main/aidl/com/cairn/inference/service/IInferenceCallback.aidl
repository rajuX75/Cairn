package com.cairn.inference.service;

interface IInferenceCallback {
    void onLoadProgress(float fraction, String stage);
    void onLoadReady(
        int ggufVersion,
        long tensorCount,
        long kvCount,
        long fileSizeBytes,
        String architecture,
        int modelContextLength,
        String chatTemplate,
        String backendInfo
    );
    void onLoadFailed(String errorCode, String technicalDetail);
    void onToken(String text, int tokenId);
    void onGenerationDone(
        int tokensGenerated,
        double tokensPerSecond,
        long ttftMs,
        int activeContextTokens,
        int sharedPrefixTokens
    );
    void onGenerationFailed(String errorCode, String technicalDetail);
    void onStatusChanged(String stateName, String thermalWarning, String unloadReason);
}
