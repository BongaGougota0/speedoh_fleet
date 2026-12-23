package automation.testing.speedoh.core;


import automation.testing.speedoh.config.SimulationConfig;

public record SimEnv(SimulationConfig cfg, RouteSimulator route) {}
