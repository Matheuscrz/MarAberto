import AudioToolbox
import Flutter
import LocalAuthentication
import PhotosUI
import Security
import UIKit

@main
@objc class AppDelegate: FlutterAppDelegate, FlutterImplicitEngineDelegate {
  private let sessionService = "org.maraberto.app.session"
  private let sessionAccount = "operator_session"
  private let biometricEnabledKey = "maraberto_biometric_enabled"

  private var isSecureWindowEnabled = false
  private var privacyOverlayView: UIVisualEffectView?
  private var pendingMediaResult: FlutterResult?
  private var sosAlarmTimer: Timer?

  override func application(
    _ application: UIApplication,
    didFinishLaunchingWithOptions launchOptions: [UIApplication.LaunchOptionsKey: Any]?
  ) -> Bool {
    NotificationCenter.default.addObserver(
      self,
      selector: #selector(handleWillResignActive),
      name: UIApplication.willResignActiveNotification,
      object: nil
    )
    NotificationCenter.default.addObserver(
      self,
      selector: #selector(handleDidBecomeActive),
      name: UIApplication.didBecomeActiveNotification,
      object: nil
    )
    NotificationCenter.default.addObserver(
      self,
      selector: #selector(handleScreenCaptureChanged),
      name: UIScreen.capturedDidChangeNotification,
      object: nil
    )
    return super.application(application, didFinishLaunchingWithOptions: launchOptions)
  }

  func didInitializeImplicitFlutterEngine(_ engineBridge: FlutterImplicitEngineBridge) {
    GeneratedPluginRegistrant.register(with: engineBridge.pluginRegistry)

    let messenger = engineBridge.applicationRegistrar.messenger()
    registerSessionChannel(messenger: messenger)
    registerBiometricChannel(messenger: messenger)
    registerWindowSecurityChannel(messenger: messenger)
    registerMediaPickerChannel(messenger: messenger)
    registerSosAlarmChannel(messenger: messenger)
  }

  // MARK: - Session Storage (iOS Keychain)

  private func registerSessionChannel(messenger: FlutterBinaryMessenger) {
    let channel = FlutterMethodChannel(
      name: "org.maraberto.app/session_storage",
      binaryMessenger: messenger
    )
    channel.setMethodCallHandler { [weak self] call, result in
      guard let self = self else {
        result(nil)
        return
      }
      switch call.method {
      case "read":
        result(self.readKeychainSession())
      case "write":
        let args = call.arguments as? [String: Any]
        guard let payload = args?["payload"] as? String else {
          result(FlutterError(code: "INVALID_ARGS", message: "Payload ausente.", details: nil))
          return
        }
        self.writeKeychainSession(payload)
        result(nil)
      case "clear":
        self.clearKeychainSession()
        result(nil)
      case "readEncrypted":
        let args = call.arguments as? [String: Any]
        let key = args?["key"] as? String ?? ""
        result(key.isEmpty ? nil : self.readKeychainValue(account: key))
      case "writeEncrypted":
        let args = call.arguments as? [String: Any]
        let key = args?["key"] as? String ?? ""
        let payload = args?["payload"] as? String
        if !key.isEmpty {
          if let payload = payload, !payload.isEmpty {
            _ = self.writeKeychainValue(account: key, payload: payload)
          } else {
            self.clearKeychainValue(account: key)
          }
        }
        result(nil)
      case "deleteEncrypted":
        let args = call.arguments as? [String: Any]
        let key = args?["key"] as? String ?? ""
        if !key.isEmpty {
          self.clearKeychainValue(account: key)
        }
        result(nil)
      default:
        result(FlutterMethodNotImplemented)
      }
    }
  }

  private func baseKeychainQuery(account: String) -> [String: Any] {
    return [
      kSecClass as String: kSecClassGenericPassword,
      kSecAttrService as String: sessionService,
      kSecAttrAccount as String: account,
    ]
  }

  private func readKeychainSession() -> String? {
    return readKeychainValue(account: sessionAccount)
  }

  private func writeKeychainSession(_ payload: String) {
    _ = writeKeychainValue(account: sessionAccount, payload: payload)
  }

  private func clearKeychainSession() {
    clearKeychainValue(account: sessionAccount)
  }

  private func readKeychainValue(account: String) -> String? {
    var query = baseKeychainQuery(account: account)
    query[kSecReturnData as String] = kCFBooleanTrue
    query[kSecMatchLimit as String] = kSecMatchLimitOne

    var item: CFTypeRef?
    let status = SecItemCopyMatching(query as CFDictionary, &item)
    guard status == errSecSuccess, let data = item as? Data else {
      return nil
    }
    return String(data: data, encoding: .utf8)
  }

  private func writeKeychainValue(account: String, payload: String) -> Bool {
    clearKeychainValue(account: account)
    guard let data = payload.data(using: .utf8) else { return false }
    var query = baseKeychainQuery(account: account)
    query[kSecValueData as String] = data
    query[kSecAttrAccessible as String] = kSecAttrAccessibleWhenUnlockedThisDeviceOnly
    return SecItemAdd(query as CFDictionary, nil) == errSecSuccess
  }

  private func clearKeychainValue(account: String) {
    SecItemDelete(baseKeychainQuery(account: account) as CFDictionary)
  }

  // MARK: - Biometric Access (Face ID / Touch ID)

  private func registerBiometricChannel(messenger: FlutterBinaryMessenger) {
    let channel = FlutterMethodChannel(
      name: "org.maraberto.app/biometric_access",
      binaryMessenger: messenger
    )
    channel.setMethodCallHandler { [weak self] call, result in
      guard let self = self else {
        result(false)
        return
      }
      switch call.method {
      case "isAvailable":
        let context = LAContext()
        var error: NSError?
        let available = context.canEvaluatePolicy(
          .deviceOwnerAuthenticationWithBiometrics,
          error: &error
        )
        result(available)
      case "isEnabled":
        result(UserDefaults.standard.bool(forKey: self.biometricEnabledKey))
      case "setEnabled":
        let args = call.arguments as? [String: Any]
        let enabled = args?["enabled"] as? Bool ?? false
        UserDefaults.standard.set(enabled, forKey: self.biometricEnabledKey)
        result(nil)
      case "authenticate":
        let args = call.arguments as? [String: Any]
        let reason = args?["reason"] as? String ?? "Autenticar no MarAberto"
        let context = LAContext()
        context.localizedFallbackTitle = "Usar senha"
        context.evaluatePolicy(
          .deviceOwnerAuthenticationWithBiometrics,
          localizedReason: reason
        ) { success, _ in
          DispatchQueue.main.async {
            result(success)
          }
        }
      default:
        result(FlutterMethodNotImplemented)
      }
    }
  }

  // MARK: - Window Security & Sensitive Clipboard

  private func registerWindowSecurityChannel(messenger: FlutterBinaryMessenger) {
    let channel = FlutterMethodChannel(
      name: "org.maraberto.app/window_security",
      binaryMessenger: messenger
    )
    channel.setMethodCallHandler { [weak self] call, result in
      guard let self = self else {
        result(nil)
        return
      }
      switch call.method {
      case "setSecure":
        let args = call.arguments as? [String: Any]
        self.isSecureWindowEnabled = args?["enabled"] as? Bool ?? false
        if !self.isSecureWindowEnabled {
          self.removePrivacyOverlay()
        }
        result(nil)
      case "copySensitive":
        let args = call.arguments as? [String: Any]
        let text = args?["text"] as? String ?? ""
        let options: [UIPasteboard.OptionsKey: Any] = [
          .localOnly: true,
          .expirationDate: Date().addingTimeInterval(120),
        ]
        UIPasteboard.general.setItems([[UIPasteboard.typeAutomatic: text]], options: options)
        result(true)
      default:
        result(FlutterMethodNotImplemented)
      }
    }
  }

  @objc private func handleWillResignActive() {
    guard isSecureWindowEnabled, privacyOverlayView == nil, let window = activeKeyWindow() else {
      return
    }
    let blur = UIVisualEffectView(effect: UIBlurEffect(style: .systemMaterial))
    blur.frame = window.bounds
    blur.autoresizingMask = [.flexibleWidth, .flexibleHeight]
    window.addSubview(blur)
    privacyOverlayView = blur
  }

  @objc private func handleDidBecomeActive() {
    if !(isSecureWindowEnabled && UIScreen.main.isCaptured) {
      removePrivacyOverlay()
    }
  }

  @objc private func handleScreenCaptureChanged() {
    if isSecureWindowEnabled && UIScreen.main.isCaptured {
      handleWillResignActive()
    } else {
      removePrivacyOverlay()
    }
  }

  private func removePrivacyOverlay() {
    privacyOverlayView?.removeFromSuperview()
    privacyOverlayView = nil
  }

  // MARK: - Native Media Picker (PHPicker + Camera)

  private func registerMediaPickerChannel(messenger: FlutterBinaryMessenger) {
    let channel = FlutterMethodChannel(
      name: "org.maraberto.app/media_picker",
      binaryMessenger: messenger
    )
    channel.setMethodCallHandler { [weak self] call, result in
      guard let self = self else {
        result(nil)
        return
      }
      switch call.method {
      case "pickImage":
        self.presentGalleryPicker(result: result)
      case "capturePhoto":
        self.presentCameraPicker(result: result)
      default:
        result(FlutterMethodNotImplemented)
      }
    }
  }

  private func presentGalleryPicker(result: @escaping FlutterResult) {
    guard pendingMediaResult == nil else {
      result(FlutterError(code: "BUSY", message: "Seleção de imagem já em andamento.", details: nil))
      return
    }
    guard let presenter = topViewController() else {
      result(nil)
      return
    }
    pendingMediaResult = result
    var config = PHPickerConfiguration()
    config.selectionLimit = 1
    config.filter = .images
    let picker = PHPickerViewController(configuration: config)
    picker.delegate = self
    presenter.present(picker, animated: true)
  }

  private func presentCameraPicker(result: @escaping FlutterResult) {
    guard pendingMediaResult == nil else {
      result(FlutterError(code: "BUSY", message: "Captura de foto já em andamento.", details: nil))
      return
    }
    guard UIImagePickerController.isSourceTypeAvailable(.camera) else {
      result(FlutterError(code: "CAMERA_UNAVAILABLE", message: "Câmera indisponível neste aparelho.", details: nil))
      return
    }
    guard let presenter = topViewController() else {
      result(nil)
      return
    }
    pendingMediaResult = result
    let picker = UIImagePickerController()
    picker.sourceType = .camera
    picker.cameraCaptureMode = .photo
    picker.delegate = self
    presenter.present(picker, animated: true)
  }

  private func finishMediaResult(_ value: Any?) {
    let callback = pendingMediaResult
    pendingMediaResult = nil
    DispatchQueue.main.async {
      callback?(value)
    }
  }

  private func compressImage(_ image: UIImage, maxDimension: CGFloat = 1600) -> Data? {
    let size = image.size
    let maxSide = max(size.width, size.height)
    let targetImage: UIImage
    if maxSide > maxDimension && maxSide > 0 {
      let scale = maxDimension / maxSide
      let newSize = CGSize(width: size.width * scale, height: size.height * scale)
      let renderer = UIGraphicsImageRenderer(size: newSize)
      targetImage = renderer.image { _ in
        image.draw(in: CGRect(origin: .zero, size: newSize))
      }
    } else {
      targetImage = image
    }
    return targetImage.jpegData(compressionQuality: 0.82)
  }

  // MARK: - SOS Alarm (Alert Sound + Vibration)

  private func registerSosAlarmChannel(messenger: FlutterBinaryMessenger) {
    let channel = FlutterMethodChannel(
      name: "org.maraberto.app/sos_alarm",
      binaryMessenger: messenger
    )
    channel.setMethodCallHandler { [weak self] call, result in
      guard let self = self else {
        result(nil)
        return
      }
      switch call.method {
      case "ensurePermission":
        result(nil)
      case "alert":
        self.startSosAlarm()
        result(nil)
      case "stop":
        self.stopSosAlarm()
        result(nil)
      default:
        result(FlutterMethodNotImplemented)
      }
    }
  }

  private func startSosAlarm() {
    stopSosAlarm()
    playSosPulse()
    sosAlarmTimer = Timer.scheduledTimer(withTimeInterval: 1.8, repeats: true) { [weak self] _ in
      self?.playSosPulse()
    }
  }

  private func playSosPulse() {
    AudioServicesPlayAlertSound(1005)
    AudioServicesPlaySystemSound(kSystemSoundID_Vibrate)
  }

  private func stopSosAlarm() {
    sosAlarmTimer?.invalidate()
    sosAlarmTimer = nil
  }

  // MARK: - Window Helpers (UIScene-safe)

  private func activeKeyWindow() -> UIWindow? {
    return UIApplication.shared.connectedScenes
      .compactMap { $0 as? UIWindowScene }
      .flatMap { $0.windows }
      .first { $0.isKeyWindow }
  }

  private func topViewController() -> UIViewController? {
    var top = activeKeyWindow()?.rootViewController
    while let presented = top?.presentedViewController {
      top = presented
    }
    return top
  }
}

extension AppDelegate: PHPickerViewControllerDelegate {
  func picker(_ picker: PHPickerViewController, didFinishPicking results: [PHPickerResult]) {
    picker.dismiss(animated: true)
    guard let provider = results.first?.itemProvider, provider.canLoadObject(ofClass: UIImage.self) else {
      finishMediaResult(nil)
      return
    }
    provider.loadObject(ofClass: UIImage.self) { [weak self] object, _ in
      guard let self = self,
            let image = object as? UIImage,
            let data = self.compressImage(image) else {
        self?.finishMediaResult(nil)
        return
      }
      self.finishMediaResult(FlutterStandardTypedData(bytes: data))
    }
  }
}

extension AppDelegate: UIImagePickerControllerDelegate, UINavigationControllerDelegate {
  func imagePickerController(
    _ picker: UIImagePickerController,
    didFinishPickingMediaWithInfo info: [UIImagePickerController.InfoKey: Any]
  ) {
    picker.dismiss(animated: true)
    guard let image = info[.originalImage] as? UIImage,
          let data = compressImage(image) else {
      finishMediaResult(nil)
      return
    }
    finishMediaResult(FlutterStandardTypedData(bytes: data))
  }

  func imagePickerControllerDidCancel(_ picker: UIImagePickerController) {
    picker.dismiss(animated: true)
    finishMediaResult(nil)
  }
}
