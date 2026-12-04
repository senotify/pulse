plugins {
    `java-library`
    id("io.spring.dependency-management")
}

description = "Event records shared by the API and future services"

java {
    toolchain {
        languageVersion = JavaLanguageVersion.of(21)
    }
}

dependencyManagement {
    imports {
        mavenBom("org.springframework.boot:spring-boot-dependencies:3.4.3")
    }
}

dependencies {
    api("com.fasterxml.jackson.core:jackson-databind")
}
