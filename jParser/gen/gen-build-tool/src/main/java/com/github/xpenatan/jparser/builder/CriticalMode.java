package com.github.xpenatan.jparser.builder;

/** INHERIT keeps the Builder decision. ENABLE requires a short, non-blocking function without upcalls. */
public enum CriticalMode { INHERIT, ENABLE, DISABLE }
