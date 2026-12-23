package com.flux.Data_Flux;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.ComponentScan;

@SpringBootApplication
@ComponentScan({"com.flux.Data_Flux", "com.flux.batch"})
public class DataFluxApplication {

	public static void main(String[] args) {
		SpringApplication.run(DataFluxApplication.class, args);
	}

}
