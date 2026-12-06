package dev.souchastnik.engine;

import dev.souchastnik.engine.IEngineCallback;

interface IEngine {
    /**
     * Загрузить модель (повторный вызов при загруженной модели — no-op;
     * параллельные вызовы сериализуются внутри сервиса).
     *   0 — готово;
     *   1 — файла модели нет;
     *   2 — движок не поднялся (нет подходящего варианта ggml-cpu или llama.cpp
     *       не загрузила модель);
     *   3 — отказано: мало свободной памяти.
     * @param maxThreads потолок потоков CPU для llama.cpp (1..4).
     */
    int load(int maxThreads);

    /** Выгрузить модель и освободить память. */
    void unload();

    boolean isLoaded();

    /**
     * Асинхронный разбор. requestId монотонно растёт; движок бросает
     * генерацию предыдущего запроса, ответ на устаревший id клиент игнорирует.
     */
    oneway void analyze(String text, long requestId, IEngineCallback cb);

    /** Отменить текущую генерацию (пользователь снова начал печатать). */
    oneway void cancel();
}
