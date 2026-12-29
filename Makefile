.DEFAULT_GOAL := help

ANDROID_DIR := android
WEB_DIR := web
KTLINT_VERSION := 2.0.0
KTLINT := .ktlint/ktlint

.PHONY: help build run run_release uninstall test format deploy-metadata deploy-web

help: ## Show this help
	@grep -E '^[a-zA-Z_-]+:.*?## .*$$' $(MAKEFILE_LIST) | sort | awk 'BEGIN {FS = ":.*?## "}; {printf "\033[36m%-20s\033[0m %s\n", $$1, $$2}'

build: ## Build release APK
	cd $(ANDROID_DIR) && ./gradlew assembleRelease

run: ## Uninstall, install and run on connected device (use DEVICE=<serial> for multiple devices)
	adb $(if $(DEVICE),-s $(DEVICE)) uninstall com.makingiants.android.banjotuner || true
	cd $(ANDROID_DIR) && $(if $(DEVICE),ANDROID_SERIAL=$(DEVICE) )./gradlew installDebug
	adb $(if $(DEVICE),-s $(DEVICE)) shell am start -n com.makingiants.android.banjotuner/.EarActivity


run_release: ## Uninstall, install and run on connected device on release (use DEVICE=<serial> for multiple devices)
	adb $(if $(DEVICE),-s $(DEVICE)) uninstall com.makingiants.android.banjotuner || true
	cd $(ANDROID_DIR) && $(if $(DEVICE),ANDROID_SERIAL=$(DEVICE) )./gradlew installRelease

uninstall: ## Uninstall app from connected device (use DEVICE=<serial> for multiple devices)
	adb $(if $(DEVICE),-s $(DEVICE)) uninstall com.makingiants.android.banjotuner

test: ## Run unit tests
	cd $(ANDROID_DIR) && ./gradlew test

$(KTLINT):
	@mkdir -p .ktlint
	@curl -sSLO "https://github.com/pinterest/ktlint/releases/download/$(KTLINT_VERSION)/ktlint" && chmod +x ktlint && mv ktlint $(KTLINT)

format: $(KTLINT) ## Format all Kotlin code with ktlint
	$(KTLINT) --format "$(ANDROID_DIR)/app/src/**/*.kt"

deploy-metadata: ## Upload metadata to Play Store via fastlane (no build)
	cd $(ANDROID_DIR) && bundle exec fastlane upload_metadata

$(WEB_DIR)/node_modules: $(WEB_DIR)/package-lock.json
	cd $(WEB_DIR) && npm ci
	@touch $@

deploy-web: $(WEB_DIR)/node_modules ## Build the landing, publish it to banjen.app and check the live site
	cd $(WEB_DIR) && npm run deploy
	@# For up to a minute after a deploy, parts of Cloudflare still serve the version before.
	cd $(WEB_DIR) && { npm run check || { sleep 60; npm run check; }; }
