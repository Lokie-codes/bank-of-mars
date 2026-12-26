package com.bankofmars.earth;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableScheduling;

@SpringBootApplication
@EnableScheduling
public class EarthCorrespondentApplication {

    public static void main(String[] args) {
        SpringApplication.run(EarthCorrespondentApplication.class, args);
    }
}
