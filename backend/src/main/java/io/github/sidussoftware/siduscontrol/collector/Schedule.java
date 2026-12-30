package io.github.sidussoftware.siduscontrol.collector;

import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.scheduling.annotation.EnableScheduling;

/** Turns on the scheduled methods. The tests call them instead, with their own clock. */
@Configuration
@Profile("!test")
@EnableScheduling
class Schedule {}
