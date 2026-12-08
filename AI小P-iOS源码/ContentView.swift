import SwiftUI
import AVFoundation
import Speech

struct ContentView: View {
    @StateObject private var speech = VoiceInput()
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @Environment(\.scenePhase) private var scenePhase
    @FocusState private var editing: Bool
    @State private var draft = ""
    @State private var press: Task<Void, Never>?
    @State private var gestureActive = false
    @State private var moved = false
    @State private var started = false
    @State private var cancelling = false
    @State private var isOpen = true

    var body: some View {
        GeometryReader { geometry in
            if isOpen {
                VStack(spacing: 0) {
                    header
                    ScrollViewReader { scroll in
                        ScrollView {
                            VStack(alignment: .leading, spacing: 10) {
                                Image("robot")
                                    .resizable()
                                    .scaledToFit()
                                    .frame(width: 26, height: 24)
                                    .accessibilityHidden(true)
                                VStack(alignment: .leading, spacing: 4) {
                                    Text("Hi，鹏友您好！")
                                    Text("我是您的AI智能顾问，任何问题都可以问我～")
                                }
                                .font(.system(size: 15))
                                .padding(16)
                                .frame(maxWidth: .infinity, alignment: .leading)
                                .background(.white, in: RoundedRectangle(cornerRadius: 12))

                                ForEach(speech.messages) { message in
                                    Text(message.text)
                                        .font(.system(size: 15))
                                        .foregroundStyle(.black.opacity(0.9))
                                        .multilineTextAlignment(.trailing)
                                        .padding(12)
                                        .background(
                                            LinearGradient(colors: [Color(hex: 0xE0E7FF), Color(hex: 0xD6EFFF)],
                                                           startPoint: .leading, endPoint: .trailing),
                                            in: RoundedRectangle(cornerRadius: 12)
                                        )
                                        .frame(maxWidth: .infinity, alignment: .trailing)
                                        .id(message.id)
                                }
                            }
                            .padding(.horizontal, 16)
                            .padding(.bottom, 12)
                        }
                        .defaultScrollAnchor(.top)
                        .scrollDismissesKeyboard(.interactively)
                        .onChange(of: speech.messages.count) { _, _ in
                            if let last = speech.messages.last {
                                withAnimation(.easeOut(duration: 0.2)) { scroll.scrollTo(last.id, anchor: .bottom) }
                            }
                        }
                    }

                    composer
                        .padding(.horizontal, 16)
                        .padding(.bottom, 16)
                        .opacity(started ? 0 : 1)
                        .accessibilityHidden(started)
                }
                .background(alignment: .bottom) {
                    ZStack(alignment: .top) {
                        Color(hex: 0xF2F3F7)
                        LinearGradient(colors: [Color(hex: 0xDAEFF8), Color(hex: 0xDADDF6), .clear],
                                       startPoint: .topLeading, endPoint: .bottomTrailing)
                            .frame(height: 200)
                        if started { glow(width: geometry.size.width, height: geometry.size.height) }
                    }
                    .ignoresSafeArea(edges: .bottom)
                    .clipped()
                }
                .overlay(alignment: .bottom) {
                    if started { voiceOverlay.allowsHitTesting(false) }
                }
            } else {
                Button("打开 AI小P") { isOpen = true }
                    .frame(maxWidth: .infinity, maxHeight: .infinity)
            }
        }
        .onChange(of: scenePhase) { _, phase in
            if phase == .background { resetPress(); speech.cancel() }
        }
        .onDisappear { resetPress(); speech.cancel() }
    }

    private var header: some View {
        Text("AI小P")
            .font(.system(size: 17, weight: .semibold))
            .frame(maxWidth: .infinity)
            .overlay(alignment: .trailing) {
                Button {
                    resetPress()
                    speech.cancel()
                    isOpen = false
                } label: {
                    Image(systemName: "xmark").frame(width: 44, height: 44)
                }
                .buttonStyle(.plain)
                .accessibilityLabel("关闭对话")
            }
            .padding(.horizontal, 12)
            .frame(height: 60)
    }

    private var composer: some View {
        HStack(spacing: 4) {
            if editing || !draft.isEmpty {
                TextField("发消息...", text: $draft)
                    .focused($editing)
                    .submitLabel(.send)
                    .onSubmit(sendText)
                    .font(.system(size: 16))
                    .frame(height: 44)
            } else {
                Text("发消息或按住说话...")
                    .font(.system(size: 15))
                    .foregroundStyle(.secondary)
                    .frame(maxWidth: .infinity, minHeight: 44, alignment: .leading)
                    .contentShape(Rectangle())
                    .gesture(pressGesture(immediate: false))
                    .accessibilityAddTraits(.isButton)
                    .accessibilityAction { editing = true }
            }
            if draft.isEmpty {
                Image(systemName: "mic.circle")
                    .font(.system(size: 24))
                    .frame(width: 44, height: 44)
                    .contentShape(Rectangle())
                    .gesture(pressGesture(immediate: true))
                    .accessibilityLabel("按住说话")
                    .accessibilityHint("松开发送，上滑取消")
                    .accessibilityAction {
                        if started {
                            resetPress()
                            speech.finish()
                        } else {
                            startRecording()
                        }
                    }
                    .accessibilityAction(named: Text("取消录音")) {
                        resetPress()
                        speech.cancel()
                    }
            } else {
                Button(action: sendText) {
                    Image(systemName: "arrow.up.circle.fill").font(.system(size: 24))
                        .frame(width: 44, height: 44)
                }
                .accessibilityLabel("发送消息")
            }
        }
        .padding(.leading, 16)
        .padding(.trailing, 4)
        .background(.white, in: RoundedRectangle(cornerRadius: 14))
        .overlay {
            RoundedRectangle(cornerRadius: 14).strokeBorder(
                LinearGradient(colors: [Color(hex: 0x80DEFA), Color(hex: 0xB0A0FA)],
                               startPoint: .leading, endPoint: .trailing), lineWidth: 1
            )
            .allowsHitTesting(false)
        }
    }

    private func pressGesture(immediate: Bool) -> some Gesture {
        DragGesture(minimumDistance: 0, coordinateSpace: .global)
            .onChanged { value in
                if !gestureActive {
                    gestureActive = true
                    if immediate {
                        startRecording()
                    } else {
                        press = Task { @MainActor in
                            try? await Task.sleep(for: .milliseconds(400))
                            guard !Task.isCancelled else { return }
                            startRecording()
                        }
                    }
                }
                if started {
                    cancelling = value.translation.height <= (cancelling ? -46 : -60)
                } else if hypot(value.translation.width, value.translation.height) > 14 {
                    moved = true
                    press?.cancel()
                }
            }
            .onEnded { value in
                let shouldSend = started && value.translation.height > (cancelling ? -46 : -60)
                let wasRecording = started
                let shouldEdit = !immediate && !started && !moved
                resetPress()
                if wasRecording {
                    if shouldSend { speech.finish() } else { speech.cancel() }
                } else if shouldEdit {
                    editing = true
                }
            }
    }

    private func startRecording() {
        editing = false
        started = true
        speech.start()
    }

    private func resetPress() {
        press?.cancel()
        press = nil
        gestureActive = false
        moved = false
        started = false
        cancelling = false
    }

    private func sendText() {
        let text = draft.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !text.isEmpty else { return }
        speech.append(text)
        draft = ""
    }

    private var voiceOverlay: some View {
        TimelineView(.animation) { timeline in
            let t = timeline.date.timeIntervalSinceReferenceDate
            VStack(spacing: 23) {
                Text(cancelling ? "松开取消" : "松开发送，上滑取消")
                    .font(.system(size: 14))
                    .foregroundStyle(cancelling ? Color(hex: 0xFF0003) : .white)

                HStack(spacing: 0) {
                    ForEach(Array(Self.barHeights.enumerated()), id: \.offset) { index, base in
                        let pulse = 0.45 + 0.55 * sin(t * 6.25 + Double(index) * 0.76)
                        Capsule()
                            .fill(cancelling ? Color(hex: 0xFF2F32) : .white)
                            .frame(width: 4, height: CGFloat(base * 0.45 + speech.level * (base * 0.65 + pulse * 21)))
                            .frame(maxWidth: .infinity)
                    }
                }
                .frame(height: 35)
                .padding(.horizontal, 26)
                .accessibilityHidden(true)
                if let error = speech.error {
                    Text(error).font(.system(size: 12)).foregroundStyle(.white)
                }
            }
            .padding(.bottom, 62)
            .frame(maxWidth: .infinity)
        }
    }

    private static let barHeights: [Double] = [7,8,11,13,10,9,11,10,9,10,9,9,11,11,11,12,11,10,11,9,9,10,9,10,11,9,11,13,11,8,7]

    private func glow(width: CGFloat, height: CGFloat) -> some View {
        let glowWidth = width * 1.65
        let glowHeight = min(740, max(400, width * 1.5))
        let tint = cancelling
            ? [Color(hex: 0xFFAABB), Color(hex: 0xFFBAC8), Color(hex: 0xFFD2DC)]
            : [Color(hex: 0x807AFA), Color(hex: 0x50AAFA)]

        return LinearGradient(colors: tint, startPoint: .leading, endPoint: .trailing)
            .frame(width: glowWidth, height: glowHeight)
            .mask {
                let radius = glowHeight * 0.46
                RadialGradient(stops: [
                    .init(color: .black, location: 0.34),
                    .init(color: .black.opacity(0.90), location: 0.48),
                    .init(color: .black.opacity(0.65), location: 0.62),
                    .init(color: .black.opacity(0.35), location: 0.76),
                    .init(color: .black.opacity(0.10), location: 0.90),
                    .init(color: .clear, location: 1)
                ], center: .center, startRadius: 0, endRadius: radius)
                .frame(width: glowHeight, height: glowHeight)
                .scaleEffect(x: glowWidth * 0.62 / radius, y: 1)
                .offset(y: glowHeight * 0.20)
            }
            .scaleEffect(reduceMotion ? 1 : 1 + CGFloat(speech.level) * 0.14, anchor: UnitPoint(x: 0.5, y: 0.76))
            .offset(y: min(320, height * 0.6) * 0.66 - (reduceMotion ? 0 : CGFloat(speech.level) * 34))
            .frame(maxHeight: .infinity, alignment: .bottom)
            .allowsHitTesting(false)
    }
}

@MainActor
private final class VoiceInput: ObservableObject {
    struct Message: Identifiable {
        let id = UUID()
        var text: String
    }

    @Published private(set) var messages: [Message] = []
    @Published private(set) var level = 0.0
    @Published private(set) var error: String?

    private let engine = AVAudioEngine()
    private let recognizer = SFSpeechRecognizer(locale: Locale(identifier: "zh-CN"))
    private var request: SFSpeechAudioBufferRecognitionRequest?
    private var recognition: SFSpeechRecognitionTask?
    private var timeout: Task<Void, Never>?
    private var sessionID: UUID?
    private var pending: Message.ID?
    private var transcript = ""
    private var movedToFinal = false
    private var tapInstalled = false
    private var audioSessionActive = false

    func append(_ text: String) { messages.append(Message(text: text)) }

    func start() {
        if pending != nil { complete() } else { cancel() }
        error = nil
        transcript = ""
        movedToFinal = false
        let id = UUID()
        sessionID = id
        Task { @MainActor in
            let allowed = await withCheckedContinuation { continuation in
                SFSpeechRecognizer.requestAuthorization {
                    continuation.resume(returning: $0 == .authorized)
                }
            }
            guard sessionID == id else { return }
            guard allowed else { error = "请允许语音识别"; return }
            let microphone = await withCheckedContinuation { continuation in
                AVAudioApplication.requestRecordPermission { continuation.resume(returning: $0) }
            }
            guard sessionID == id else { return }
            guard microphone else { error = "请允许使用麦克风"; return }
            guard let recognizer, recognizer.isAvailable else {
                error = "语音识别暂不可用"
                return
            }
            do { try beginCapture(recognizer: recognizer, id: id) }
            catch {
                resetCapture()
                self.error = "无法启动录音，请重试"
            }
        }
    }

    private func beginCapture(recognizer: SFSpeechRecognizer, id: UUID) throws {
        let audio = AVAudioSession.sharedInstance()
        try audio.setCategory(.record, mode: .measurement)
        try audio.setActive(true)
        audioSessionActive = true

        let request = SFSpeechAudioBufferRecognitionRequest()
        request.shouldReportPartialResults = true
        self.request = request
        recognition = recognizer.recognitionTask(with: request) { [weak self] result, error in
            let text = result?.bestTranscription.formattedString
            let isFinal = result?.isFinal == true
            let failed = error != nil
            Task { @MainActor [weak self] in
                guard let self, self.sessionID == id else { return }
                if let text, !text.isEmpty { self.transcript = text }
                if isFinal || failed {
                    self.movedToFinal = true
                    if self.pending != nil { self.complete() }
                }
            }
        }

        let input = engine.inputNode
        let format = input.outputFormat(forBus: 0)
        guard format.sampleRate > 0 && format.channelCount > 0 else {
            throw CaptureError.invalidInput
        }
        input.installTap(onBus: 0, bufferSize: 1024, format: format) { [weak self] buffer, _ in
            request.append(buffer)
            guard let channel = buffer.floatChannelData?[0], buffer.frameLength > 0 else { return }
            var squares: Float = 0
            for sample in 0..<Int(buffer.frameLength) {
                squares += channel[sample] * channel[sample]
            }
            let rms = Double(sqrt(squares / Float(buffer.frameLength)))
            Task { @MainActor [weak self] in
                guard let self, self.sessionID == id, self.pending == nil else { return }
                let target = min(1, sqrt(max(0, rms - 0.006) * 11))
                self.level += (target - self.level) * (target > self.level ? 0.28 : 0.09)
            }
        }
        tapInstalled = true
        engine.prepare()
        try engine.start()
    }

    func finish() {
        guard let id = sessionID, pending == nil else { return }
        stopInput()
        request?.endAudio()
        let message = Message(text: "正在转写…")
        messages.append(message)
        pending = message.id
        if movedToFinal || request == nil {
            complete()
            return
        }
        timeout = Task { @MainActor in
            try? await Task.sleep(for: .seconds(5))
            guard !Task.isCancelled, self.sessionID == id else { return }
            self.complete()
        }
    }

    func cancel() {
        if let pending { messages.removeAll { $0.id == pending } }
        pending = nil
        resetCapture()
    }

    private func complete() {
        if let pending, let index = messages.firstIndex(where: { $0.id == pending }) {
            messages[index].text = transcript.isEmpty ? (error ?? "未识别到语音，请重试。") : transcript
        }
        pending = nil
        resetCapture()
    }

    private func stopInput() {
        engine.stop()
        if tapInstalled {
            engine.inputNode.removeTap(onBus: 0)
            tapInstalled = false
        }
        level = 0
    }

    private func resetCapture() {
        sessionID = nil
        timeout?.cancel()
        timeout = nil
        stopInput()
        recognition?.cancel()
        recognition = nil
        request = nil
        if audioSessionActive {
            try? AVAudioSession.sharedInstance().setActive(false, options: .notifyOthersOnDeactivation)
            audioSessionActive = false
        }
    }

    private enum CaptureError: Error { case invalidInput }
}

private extension Color {
    init(hex: UInt32) {
        self.init(red: Double((hex >> 16) & 255) / 255,
                  green: Double((hex >> 8) & 255) / 255,
                  blue: Double(hex & 255) / 255)
    }
}
