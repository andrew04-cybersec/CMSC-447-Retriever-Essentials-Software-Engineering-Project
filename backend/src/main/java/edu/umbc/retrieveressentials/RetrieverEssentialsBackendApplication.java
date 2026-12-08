package edu.umbc.retrieveressentials;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

@org.springframework.scheduling.annotation.EnableScheduling
@SpringBootApplication
public class RetrieverEssentialsBackendApplication {

	public static void main(String[] args) {
		SpringApplication.run(RetrieverEssentialsBackendApplication.class, args);
	}

}
