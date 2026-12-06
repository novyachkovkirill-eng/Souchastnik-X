// Souchastnik X — модуль юридического анализатора.
// Перенесён из оригинального «Соучастника» (github.com/MShverdiakov/souchastnik, GPL-3.0):
// llama.cpp-мост, движок в отдельном процессе :engine, словарь триггеров.
plugins {
    id("com.android.library")
}

android {
    namespace = "dev.souchastnik"
    compileSdk = 37
    ndkVersion = "28.0.13004108"

    defaultConfig {
        minSdk = 28
        consumerProguardFiles("consumer-rules.pro")

        ndk { abiFilters += "arm64-v8a" }

        externalNativeBuild {
            cmake {
                // Как в оригинале: ядра ggml-cpu собираются во всех вариантах arm64
                // и выбираются на устройстве в рантайме (armv8.0 … armv9.2).
                arguments += listOf(
                    "-DCMAKE_BUILD_TYPE=Release",
                    "-DGGML_BACKEND_DL=ON",
                    "-DGGML_CPU_ALL_VARIANTS=ON",
                    "-DLLAMA_CURL=OFF",
                    "-DLLAMA_BUILD_TOOLS=OFF",
                    "-DLLAMA_BUILD_EXAMPLES=OFF",
                    "-DLLAMA_BUILD_TESTS=OFF",
                    "-DLLAMA_BUILD_SERVER=OFF",
                    "-DGGML_LLAMAFILE=OFF",
                    "-DGGML_OPENMP=OFF",
                    "-DANDROID_STL=c++_shared",
                )
                cppFlags += "-O3"
            }
        }
    }

    externalNativeBuild {
        cmake {
            path = file("src/main/cpp/CMakeLists.txt")
            version = "3.22.1"
        }
    }

    buildFeatures {
        aidl = true
        buildConfig = false
    }

    buildTypes {
        create("nouserlib")
        create("runTests")
        create("debugNoMinify")
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    testOptions {
        unitTests.isReturnDefaultValues = true
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.17.0")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
}
