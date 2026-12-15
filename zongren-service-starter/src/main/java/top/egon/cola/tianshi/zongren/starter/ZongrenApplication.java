package top.egon.cola.tianshi.zongren.starter;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

import java.util.TimeZone;

@SpringBootApplication(scanBasePackages = "top.egon.cola.tianshi.zongren")
public class ZongrenApplication {

    public static void main(String[] args) {
        TimeZone.setDefault(TimeZone.getTimeZone("UTC"));
        SpringApplication.run(ZongrenApplication.class, args);
    }
}
