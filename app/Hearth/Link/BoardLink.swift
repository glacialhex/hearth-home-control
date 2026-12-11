import Foundation

/// Where the app is in reaching a board.
enum LinkStatus: Equatable {
    case disconnected
    case bluetoothOff
    case unauthorized
    case unsupported
    case searching
    case connecting(String)
    case connected(String)

    var isConnected: Bool {
        if case .connected = self { true } else { false }
    }

    var deviceName: String? {
        switch self {
        case .connecting(let name), .connected(let name): name
        default: nil
        }
    }
}

/// A two-way text link to a board: Bluetooth LE, or the built-in demo board.
@MainActor
protocol BoardLink: AnyObject {
    var status: LinkStatus { get }
    /// Called with every complete line the board sends.
    var onLine: ((String) -> Void)? { get set }
    /// Called whenever `status` changes.
    var onStatusChange: ((LinkStatus) -> Void)? { get set }
    /// Sends one line; the link adds the newline.
    func send(_ line: String)
    func disconnect()
}
