import SwiftUI
import BanjenCore

struct EarView: View {
    @State private var viewModel = EarViewModel()
    @State private var showSettings = false
    @State private var bottomInset: CGFloat = 0
    @State private var topInset: CGFloat = 0
    @State private var isShort = false
    @State private var adIsDue = false
    @State private var adIsBuilt = false
    @ScaledMetric(relativeTo: .callout) private var textPercent = 100.0
    @Environment(\.scenePhase) private var scenePhase

    private static let adAfterTapMs = 1500

    private var mic: MicCheckState { viewModel.tuner.state }
    private var textScale: MicTextScale { MicTextScale(textPercent / 100) }

    /// No ad while the microphone is on or the line about it shows, and none under a finger that just tapped.
    private var screenIsIdle: Bool {
        viewModel.selectedStringIndex == -1 && !mic.enabled && !viewModel.micJustTurnedOff
            && !showSettings && viewModel.micAccess.sheet == .none
    }

    /// Full volume is wrong advice for headphones, and the warning must never cover the match.
    private var showsVolumeWarning: Bool {
        viewModel.isVolumeLow && !viewModel.micJustTurnedOff
            && (!mic.listening || (mic.phase == .tone && !mic.headphones))
    }

    var body: some View {
        // Full-screen ZStack (mirrors Android's Box.fillMaxSize): the canvas bleeds to
        // every edge so the strings reach the very bottom and the vignette radius matches.
        ZStack {
            // Background behind everything (incl. status-bar & home-indicator areas)
            AppColors.background.ignoresSafeArea()

            // Canvas fills the entire screen, edge to edge
            BanjoStringCanvas(
                notes: viewModel.currentTuning.notes,
                selectedString: viewModel.selectedStringIndex,
                tuner: viewModel.tuner,
                micWords: micWords(viewModel.micMessage),
                textScale: textScale,
                bottomInset: bottomInset,
                topInset: topInset,
                onStringSelected: { index in
                    guard !viewModel.sessionModeActive else { return }
                    viewModel.selectString(index)
                }
            )
            .ignoresSafeArea()

            // Top overlay row + volume-low banner (respect safe areas — inset below status bar)
            VStack(spacing: 0) {
                CanvasOverlayRow(
                    showsName: !(isShort && viewModel.sessionOffersNext),
                    isSessionActive: viewModel.sessionModeActive,
                    isStringActive: viewModel.selectedStringIndex >= 0,
                    onSessionClick: { viewModel.startSessionMode() },
                    onSettingsClick: { showSettings = true },
                    onStopClick: { viewModel.exitSessionMode() }
                )
                .padding(.horizontal, 12)
                .padding(.vertical, 8)
                .overlay {
                    if isShort { nextStringButton.padding(.horizontal, 64) }
                }

                // Here nothing else is, so that no text makes room for it. A short screen has the labels here: there
                // the button takes the place of the app's name.
                if !isShort { nextStringButton }

                Spacer()

                if showsVolumeWarning {
                    VolumeLowBanner()
                        .padding(.bottom, mic.enabled ? CGFloat(textScale.stripHeight) + 12 : 12)
                }
            }

            // Floats over the canvas bottom, 8pt above the safe area — never a layout-shifting slot.
            if adIsBuilt {
                VStack {
                    Spacer()
                    AdBannerView(isVisible: screenIsIdle && adIsDue)
                        .frame(width: 320, height: 50)
                        .padding(.bottom, 8)
                }
            }

            VStack(spacing: 0) {
                Spacer()
                if mic.enabled {
                    MicAdviceElement(text: viewModel.micAdviceText)
                    MicCheckStrip(state: mic, scale: textScale) { viewModel.onMicEvent(.turnedOff) }
                } else {
                    // Sits above the banner's place whether or not the banner shows, so it never moves.
                    MicCheckButton { viewModel.askForMicCheck() }
                        .padding(.horizontal, 16)
                        .padding(.bottom, 78)
                }
            }

            if viewModel.micJustTurnedOff && !mic.enabled {
                VStack {
                    Spacer()
                    MicOffNotice()
                        .padding(.horizontal, 16)
                        .padding(.bottom, 8)
                }
            }
        }
        .onGeometryChange(for: CGFloat.self) { $0.safeAreaInsets.bottom } action: { bottomInset = $0 }
        .onGeometryChange(for: CGFloat.self) { $0.safeAreaInsets.top } action: { topInset = $0 }
        .onGeometryChange(for: Bool.self) {
            StringLayout.isShort(height: $0.size.height + $0.safeAreaInsets.top + $0.safeAreaInsets.bottom)
        } action: { isShort = $0 }
        .task(id: screenIsIdle) {
            adIsDue = false
            guard screenIsIdle else { return }
            do { try await Task.sleep(for: .milliseconds(Self.adAfterTapMs)) } catch { return }
            adIsDue = true
            adIsBuilt = true
        }
        .sheet(isPresented: $showSettings, onDismiss: { viewModel.settingsClosed() }) {
            SettingsSheet(viewModel: viewModel)
                .presentationDetents([.medium, .large])
        }
        .sheet(isPresented: isShowing(.explain)) {
            MicIntroSheet(
                onContinue: { viewModel.onMicEvent(.continued) },
                onNotNow: { viewModel.onMicEvent(.dismissed) }
            )
        }
        .sheet(isPresented: isShowing(.help)) {
            MicHelpSheet(
                onOpenSettings: { viewModel.onMicEvent(.openedSettings) },
                onKeepByEar: { viewModel.onMicEvent(.dismissed) }
            )
        }
        .onChange(of: scenePhase) { _, newPhase in
            // The system's microphone question makes the app inactive, not backgrounded: keep the string then.
            switch newPhase {
            case .background: viewModel.onBackground()
            case .active: viewModel.onForeground()
            default: break
            }
        }
        .onOpenURL { url in
            handleDeepLink(url)
        }
        .onDisappear {
            viewModel.release()
        }
    }

    @ViewBuilder
    private var nextStringButton: some View {
        if viewModel.sessionOffersNext {
            MicNextStringButton(isLast: viewModel.sessionIsOnLastString) { viewModel.nextSessionString() }
        }
    }

    private func isShowing(_ sheet: MicSheet) -> Binding<Bool> {
        Binding(
            get: { viewModel.micAccess.sheet == sheet },
            set: { if !$0 { viewModel.onMicEvent(.dismissed) } }
        )
    }

    // MARK: - Deep link

    private func handleDeepLink(_ url: URL) {
        guard url.scheme == "banjen", url.host == "play",
              let components = URLComponents(url: url, resolvingAgainstBaseURL: false),
              let indexStr = components.queryItems?.first(where: { $0.name == "string" })?.value,
              let index = Int(indexStr)
        else { return }
        viewModel.onAutoplay(stringIndex: index)
    }
}

// MARK: - CanvasOverlayRow

private struct CanvasOverlayRow: View {
    let showsName: Bool
    let isSessionActive: Bool
    let isStringActive: Bool
    let onSessionClick: () -> Void
    let onSettingsClick: () -> Void
    let onStopClick: () -> Void

    var body: some View {
        HStack {
            // Single toggle: Play when idle, Stop while a session is running.
            SessionToggleButton(
                isSessionActive: isSessionActive,
                onSession: onSessionClick,
                onStop: onStopClick
            )

            Spacer()

            Text("BANJEN")
                .font(.system(size: 20, weight: .medium))
                .foregroundColor(AppColors.title)
                .tracking(4)
                .opacity(showsName ? 1 : 0)

            Spacer()

            PillIconButton(
                image: "GearIcon",
                label: String(localized: "settings_label"),
                action: onSettingsClick
            )
        }
        // Keep chrome fully visible during a session so Stop stays clear; only dim
        // when a single string is manually being played.
        .opacity(isStringActive && !isSessionActive ? 0.35 : 1.0)
        .animation(.easeInOut(duration: 0.3), value: isStringActive)
    }
}

// MARK: - SessionToggleButton
// Play/Stop toggle pill. Cross-fades, scales and rotates between the two icons
// (micro-interaction) as the session starts/stops.
private struct SessionToggleButton: View {
    let isSessionActive: Bool
    let onSession: () -> Void
    let onStop: () -> Void

    var body: some View {
        Button(action: { isSessionActive ? onStop() : onSession() }) {
            ZStack {
                Image("PlayIcon")
                    .resizable().scaledToFit()
                    .frame(width: 24, height: 24)
                    .foregroundColor(AppColors.wordmark)
                    .opacity(isSessionActive ? 0 : 1)
                    .scaleEffect(isSessionActive ? 0.5 : 1)
                    .rotationEffect(.degrees(isSessionActive ? -90 : 0))

                Image("StopIcon")
                    .resizable().scaledToFit()
                    .frame(width: 24, height: 24)
                    .foregroundColor(AppColors.wordmark)
                    .opacity(isSessionActive ? 1 : 0)
                    .scaleEffect(isSessionActive ? 1 : 0.5)
                    .rotationEffect(.degrees(isSessionActive ? 0 : 90))
            }
            .frame(width: 48, height: 48)
            .background(AppColors.pillBg)
            .clipShape(Capsule())
            .overlay(Capsule().stroke(AppColors.pillBorder, lineWidth: 1))
        }
        .buttonStyle(PressScaleButtonStyle())
        .animation(.spring(response: 0.35, dampingFraction: 0.7), value: isSessionActive)
        .accessibilityLabel(isSessionActive
            ? String(localized: "session_stop")
            : String(localized: "session_mode_label"))
    }
}

// MARK: - PillIconButton

private struct PillIconButton: View {
    let image: String
    let label: String
    let action: () -> Void

    var body: some View {
        Button(action: action) {
            Image(image)
                .resizable()
                .scaledToFit()
                .frame(width: 24, height: 24)
                .foregroundColor(AppColors.wordmark)
                .frame(width: 48, height: 48)
                .background(AppColors.pillBg)
                .clipShape(Capsule())
                .overlay(Capsule().stroke(AppColors.pillBorder, lineWidth: 1))
        }
        .buttonStyle(PressScaleButtonStyle())
        .accessibilityLabel(label)
    }
}

// Press-scale feedback via ButtonStyle (no competing gesture → taps stay reliable).
private struct PressScaleButtonStyle: ButtonStyle {
    func makeBody(configuration: Configuration) -> some View {
        configuration.label
            .scaleEffect(configuration.isPressed ? 0.92 : 1.0)
            .animation(.easeInOut(duration: 0.1), value: configuration.isPressed)
    }
}

// MARK: - VolumeLowBanner

private struct VolumeLowBanner: View {
    var body: some View {
        HStack(spacing: 8) {
            Image(systemName: "speaker.slash.fill")
                .foregroundColor(AppColors.accent)
            Text(String(localized: "volume_low_message"))
                .font(.caption)
                .foregroundColor(AppColors.wordmark)
                .multilineTextAlignment(.leading)
        }
        .padding(.horizontal, 16)
        .padding(.vertical, 10)
        .background(AppColors.pillBg)
        .clipShape(RoundedRectangle(cornerRadius: 12))
        .overlay(
            RoundedRectangle(cornerRadius: 12)
                .stroke(AppColors.pillBorder, lineWidth: 1)
        )
        .padding(.horizontal, 16)
    }
}

