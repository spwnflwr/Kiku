import Foundation
import Security

/// Keeps the network account in the iOS Keychain, encrypted by the phone's hardware and left out of backups.
enum Secrets {
    private static let service = "com.kiku.player.network"

    private static var query: [String: Any] {
        [kSecClass as String: kSecClassGenericPassword, kSecAttrService as String: service]
    }

    static func save(user: String, password: String) -> Bool {
        clear()
        var item = query
        item[kSecAttrAccount as String] = user
        item[kSecValueData as String] = Data(password.utf8)
        item[kSecAttrAccessible as String] = kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly
        return SecItemAdd(item as CFDictionary, nil) == errSecSuccess
    }

    static func load() -> (user: String, password: String)? {
        var search = query
        search[kSecReturnAttributes as String] = true
        search[kSecReturnData as String] = true
        search[kSecMatchLimit as String] = kSecMatchLimitOne
        var found: CFTypeRef?
        guard SecItemCopyMatching(search as CFDictionary, &found) == errSecSuccess,
              let item = found as? [String: Any],
              let user = item[kSecAttrAccount as String] as? String,
              let data = item[kSecValueData as String] as? Data,
              let password = String(data: data, encoding: .utf8) else { return nil }
        return (user, password)
    }

    static func clear() {
        SecItemDelete(query as CFDictionary)
    }

    /// Nobody has to think of it or type it, and because the network sends it unencrypted, it can't be a reused password.
    static func newPassword() -> String {
        var bytes = [UInt8](repeating: 0, count: 18)
        guard SecRandomCopyBytes(kSecRandomDefault, bytes.count, &bytes) == errSecSuccess else {
            return UUID().uuidString + UUID().uuidString
        }
        return Data(bytes).base64EncodedString()
            .replacingOccurrences(of: "+", with: "-")
            .replacingOccurrences(of: "/", with: "_")
            .replacingOccurrences(of: "=", with: "")
    }
}
