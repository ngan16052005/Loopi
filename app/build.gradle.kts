import groovy.json.JsonSlurper
import org.gradle.api.DefaultTask
import org.gradle.api.GradleException
import org.gradle.api.file.ConfigurableFileCollection
import org.gradle.api.provider.Property
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.InputFiles
import org.gradle.api.tasks.Optional
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction
import java.io.File

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.google.services)
}

android {
    namespace = "com.campus.share"
    compileSdk = 37
    // Live staging checks are opt-in; regular instrumentation still targets debug.
    testBuildType = providers.gradleProperty("loopiTestBuildType").orElse("debug").get().also {
        if (it !in listOf("debug", "staging")) {
            throw GradleException("loopiTestBuildType must be debug or staging.")
        }
    }

    defaultConfig {
        applicationId = "com.campus.share"
        minSdk = 24
        targetSdk = 36
        versionCode = 1
        versionName = "1.0"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    buildTypes {
        create("staging") {
            initWith(getByName("debug"))
            applicationIdSuffix = ".staging"
            versionNameSuffix = "-staging"
            signingConfig = signingConfigs.getByName("debug")
            matchingFallbacks += listOf("debug")
        }
        release {
            isMinifyEnabled = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures {
        viewBinding = true
    }
}

abstract class ValidateStagingFirebaseConfig : DefaultTask() {
    @get:InputFiles
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val stagingConfigFiles: ConfigurableFileCollection

    @get:InputFiles
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val otherConfigFiles: ConfigurableFileCollection

    @get:Input
    abstract val expectedPackage: Property<String>

    @get:Input
    @get:Optional
    abstract val expectedProjectId: Property<String>

    @TaskAction
    fun validateConfiguration() {
        val configFile = stagingConfigFiles.singleFile
        if (!configFile.isFile) {
            throw GradleException(
                "Staging requires app/src/staging/google-services.json. " +
                    "Download it from a separate Firebase staging project after registering " +
                    "the Android package ${expectedPackage.get()}. The shared Firebase config is not used."
            )
        }
        val config = readConfig(configFile)
        val stagingProjectId = projectId(config, configFile)
        val packages = (config["client"] as? List<*>)?.mapNotNull { client ->
            val info = (client as? Map<*, *>)?.get("client_info") as? Map<*, *>
            val androidInfo = info?.get("android_client_info") as? Map<*, *>
            androidInfo?.get("package_name") as? String
        }.orEmpty()
        if (expectedPackage.get() !in packages) {
            throw GradleException(
                "app/src/staging/google-services.json has no Android client for ${expectedPackage.get()}. " +
                    "Register that package in your Firebase staging project and download its config."
            )
        }
        val pinnedProjectId = expectedProjectId.orNull
        if (pinnedProjectId != null && stagingProjectId != pinnedProjectId) {
            throw GradleException(
                "Staging Firebase project '$stagingProjectId' does not match " +
                    "-PloopiStagingProjectId=$pinnedProjectId."
            )
        }
        for (otherFile in otherConfigFiles.files.filter { it.isFile }) {
            val otherProjectId = projectId(readConfig(otherFile), otherFile)
            if (stagingProjectId == otherProjectId) {
                throw GradleException(
                    "Staging must use a separate Firebase project. Its project '$stagingProjectId' " +
                        "is also configured in ${otherFile.path}. Download the config of a separate staging project."
                )
            }
        }
        logger.lifecycle("Validated staging Firebase project '{}' for {}.", stagingProjectId, expectedPackage.get())
    }

    private fun readConfig(file: File): Map<*, *> {
        try {
            return JsonSlurper().parse(file) as? Map<*, *>
                ?: throw GradleException("Firebase config ${file.path} must be a JSON object.")
        } catch (error: Exception) {
            throw GradleException("Cannot validate Firebase config ${file.path}: valid JSON is required.", error)
        }
    }

    private fun projectId(config: Map<*, *>, file: File): String {
        val info = config["project_info"] as? Map<*, *>
        val id = (info?.get("project_id") as? String)?.trim()
        if (id.isNullOrEmpty()) {
            throw GradleException("Firebase config ${file.path} must contain a non-empty project_info.project_id.")
        }
        return id
    }
}

val validateStagingFirebaseConfig = tasks.register<ValidateStagingFirebaseConfig>("validateStagingFirebaseConfig") {
    group = "verification"
    description = "Checks that staging has its own Firebase project and Android client."
    stagingConfigFiles.from(layout.projectDirectory.file("src/staging/google-services.json"))
    otherConfigFiles.from(
        layout.projectDirectory.file("google-services.json"),
        layout.projectDirectory.file("src/debug/google-services.json"),
        layout.projectDirectory.file("src/release/google-services.json")
    )
    expectedPackage.set("com.campus.share.staging")
    expectedProjectId.set(providers.gradleProperty("loopiStagingProjectId"))
}

tasks.matching { it.name == "processStagingGoogleServices" || it.name == "preStagingBuild" }.configureEach {
    dependsOn(validateStagingFirebaseConfig)
}

// Fail early for release if there is no app-wide or release-specific Firebase config.
// The Google Services plugin validates JSON syntax and applicationId matching.
tasks.matching { it.name == "preReleaseBuild" }.configureEach {
    dependsOn("processReleaseGoogleServices")
}

dependencies {
    implementation(platform(libs.firebase.bom))
    implementation(libs.firebase.auth)
    implementation(libs.firebase.firestore)
    implementation(libs.firebase.storage)
    implementation(libs.androidx.credentials)
    implementation(libs.androidx.credentials.play.services.auth)
    implementation(libs.googleid)
    implementation(libs.appcompat)
    implementation(libs.material)
    implementation(libs.constraintlayout)
    implementation(libs.core.splashscreen)
    implementation(libs.exifinterface)
    implementation(libs.swiperefreshlayout)
    implementation("androidx.viewpager2:viewpager2:1.1.0")
    implementation("androidx.recyclerview:recyclerview:1.3.2")
    implementation("androidx.cardview:cardview:1.0.0")
    implementation("com.github.bumptech.glide:glide:4.16.0")
    implementation("com.google.code.gson:gson:2.10.1")
    testImplementation(libs.junit)
    androidTestImplementation(libs.ext.junit)
    androidTestImplementation(libs.espresso.core)
}
