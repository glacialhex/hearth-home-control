import CoreBluetooth
import Foundation
import Observation

/// A board or BLE-UART module found while scanning.
struct DiscoveredDevice: Identifiable, Equatable {
    let id: UUID
    var name: String
    var rssi: Int
    var isLikelyBoard: Bool
    var lastSeen: Date
}

/// Bluetooth LE link to the board through a BLE-UART module.
///
/// iPhones can't open Bluetooth Classic serial ports, so the HC-05 the course
/// specifies is invisible to iOS. The board therefore carries a second, BLE module
/// on UART5 (PE4/PE5). Two families of module are supported:
///   * HM-10 and its clones (AT-09, MLT-BT05, JDY-08, HC-08...): service FFE0.
///   * Nordic UART Service (nRF, ESP32 bridges, Adafruit Bluefruit): 6E400001...
/// Clones differ in which characteristic notifies and which accepts writes, so they
/// are picked by their properties rather than by fixed UUIDs.
@Observable
final class BluetoothLink: NSObject, BoardLink {
    static let hm10Service = CBUUID(string: "FFE0")
    static let nusService = CBUUID(string: "6E400001-B5A3-F393-E0A9-E50E24DCCA9E")
    static let nusWrite = CBUUID(string: "6E400002-B5A3-F393-E0A9-E50E24DCCA9E")
    static let nusNotify = CBUUID(string: "6E400003-B5A3-F393-E0A9-E50E24DCCA9E")
    private static let rememberedKey = "hearth.bluetooth.peripheral"
    private static let restoreID = "com.glacialhex.hearth.central"
    private static let boardNameHints = ["HM", "BT05", "BT-05", "JDY", "AT-09", "HC-08", "CC41", "HEARTH", "MLT", "BLE"]

    private(set) var status: LinkStatus = .disconnected {
        didSet { if status != oldValue { onStatusChange?(status) } }
    }
    private(set) var devices: [DiscoveredDevice] = []
    private(set) var isScanning = false
    private(set) var signal: Int?
    private(set) var connectedName: String?

    @ObservationIgnored var onLine: ((String) -> Void)?
    @ObservationIgnored var onStatusChange: ((LinkStatus) -> Void)?

    @ObservationIgnored private var central: CBCentralManager?
    @ObservationIgnored private var known: [UUID: CBPeripheral] = [:]
    @ObservationIgnored private var peripheral: CBPeripheral?
    @ObservationIgnored private var notifyCharacteristic: CBCharacteristic?
    @ObservationIgnored private var writeCharacteristic: CBCharacteristic?
    @ObservationIgnored private var servicesLeft = 0
    @ObservationIgnored private var framer = LineFramer()
    @ObservationIgnored private var outbox: [Data] = []
    @ObservationIgnored private var queuedLines: [String] = []
    @ObservationIgnored private var wantsScan = false
    @ObservationIgnored private var userDisconnected = false
    @ObservationIgnored private var signalTimer: Timer?

    var rememberedDevice: UUID? {
        UserDefaults.standard.string(forKey: Self.rememberedKey).flatMap(UUID.init(uuidString:))
    }

    /// Creates the central manager (this is what shows the Bluetooth permission prompt)
    /// and reconnects to the remembered board, if there is one.
    func start() {
        guard central == nil else { return }
        central = CBCentralManager(delegate: self, queue: .main, options: [
            CBCentralManagerOptionShowPowerAlertKey: true,
            CBCentralManagerOptionRestoreIdentifierKey: Self.restoreID,
        ])
    }

    func startScan() {
        start()
        wantsScan = true
        devices.removeAll()
        beginScanIfPossible()
    }

    func stopScan() {
        wantsScan = false
        central?.stopScan()
        isScanning = false
        if case .searching = status { status = .disconnected }
    }

    func connect(to id: UUID) {
        guard let central, let target = known[id] ?? central.retrievePeripherals(withIdentifiers: [id]).first else { return }
        stopScan()
        if let peripheral, peripheral.identifier != id {
            central.cancelPeripheralConnection(peripheral)
        }
        userDisconnected = false
        UserDefaults.standard.set(id.uuidString, forKey: Self.rememberedKey)
        adopt(target)
        status = .connecting(displayName(of: target))
        central.connect(target)
    }

    func send(_ line: String) {
        guard writeCharacteristic != nil, peripheral?.state == .connected else {
            if queuedLines.count < 16 { queuedLines.append(line) }
            return
        }
        enqueue(Data((line + "\n").utf8))
    }

    func disconnect() {
        userDisconnected = true
        stopScan()
        if let peripheral { central?.cancelPeripheralConnection(peripheral) }
        teardown()
        status = .disconnected
    }

    /// Disconnects and stops reconnecting to this board on later launches.
    func forget() {
        UserDefaults.standard.removeObject(forKey: Self.rememberedKey)
        disconnect()
    }

    // MARK: - Internals

    private func beginScanIfPossible() {
        guard wantsScan, let central, central.state == .poweredOn else { return }
        // No service filter: several clones don't put FFE0 in their advertisement.
        central.scanForPeripherals(withServices: nil, options: [CBCentralManagerScanOptionAllowDuplicatesKey: true])
        isScanning = true
        if peripheral == nil { status = .searching }
    }

    private func adopt(_ target: CBPeripheral) {
        peripheral = target
        target.delegate = self
        known[target.identifier] = target
    }

    private func teardown() {
        signalTimer?.invalidate()
        signalTimer = nil
        peripheral = nil
        notifyCharacteristic = nil
        writeCharacteristic = nil
        outbox.removeAll()
        framer.reset()
        signal = nil
        connectedName = nil
    }

    private func displayName(of target: CBPeripheral) -> String {
        target.name ?? devices.first(where: { $0.id == target.identifier })?.name ?? "Board"
    }

    private func enqueue(_ data: Data) {
        guard let peripheral, let characteristic = writeCharacteristic else { return }
        let type: CBCharacteristicWriteType = characteristic.properties.contains(.writeWithoutResponse) ? .withoutResponse : .withResponse
        let chunk = max(20, min(peripheral.maximumWriteValueLength(for: type), 180))
        var offset = 0
        while offset < data.count {
            let end = min(offset + chunk, data.count)
            outbox.append(data.subdata(in: offset..<end))
            offset = end
        }
        flush()
    }

    private func flush() {
        guard let peripheral, let characteristic = writeCharacteristic else { return }
        if characteristic.properties.contains(.writeWithoutResponse) {
            while !outbox.isEmpty, peripheral.canSendWriteWithoutResponse {
                peripheral.writeValue(outbox.removeFirst(), for: characteristic, type: .withoutResponse)
            }
        } else if let next = outbox.first {
            // With-response writes go one at a time; didWriteValueFor sends the next.
            peripheral.writeValue(next, for: characteristic, type: .withResponse)
        }
    }

    private func chooseCharacteristics(of target: CBPeripheral) {
        let services = target.services ?? []
        let all = services.flatMap { service in (service.characteristics ?? []).map { (service.uuid, $0) } }
        func pick(in service: CBUUID?) -> (CBCharacteristic, CBCharacteristic)? {
            let pool = all.filter { service == nil || $0.0 == service }.map(\.1)
            let notify = pool.first { $0.uuid == Self.nusNotify }
                ?? pool.first { $0.properties.contains(.notify) || $0.properties.contains(.indicate) }
            let write = pool.first { $0.uuid == Self.nusWrite }
                ?? pool.first { $0.properties.contains(.writeWithoutResponse) }
                ?? pool.first { $0.properties.contains(.write) }
            guard let notify, let write else { return nil }
            return (notify, write)
        }
        let standard: Set<CBUUID> = [CBUUID(string: "1800"), CBUUID(string: "1801"), CBUUID(string: "180A"), CBUUID(string: "180F")]
        let generic = services.first { !standard.contains($0.uuid) }?.uuid
        guard let (notify, write) = pick(in: Self.nusService) ?? pick(in: Self.hm10Service) ?? generic.flatMap({ pick(in: $0) }) else {
            // Not a serial module: give up on it rather than retrying forever.
            userDisconnected = true
            central?.cancelPeripheralConnection(target)
            return
        }
        notifyCharacteristic = notify
        writeCharacteristic = write
        target.setNotifyValue(true, for: notify)
    }

    private func didBecomeReady(_ target: CBPeripheral) {
        let name = displayName(of: target)
        connectedName = name
        status = .connected(name)
        target.readRSSI()
        signalTimer?.invalidate()
        signalTimer = Timer.scheduledTimer(withTimeInterval: 3, repeats: true) { [weak self] _ in
            MainActor.assumeIsolated { self?.peripheral?.readRSSI() }
        }
        let backlog = queuedLines
        queuedLines.removeAll()
        backlog.forEach(send)
    }

    private func reconnectRemembered() {
        guard !userDisconnected, peripheral == nil, let central, let id = rememberedDevice,
              let target = central.retrievePeripherals(withIdentifiers: [id]).first else { return }
        adopt(target)
        status = .connecting(displayName(of: target))
        // A pending connect never times out: iOS completes it whenever the board is in range.
        central.connect(target)
    }
}

// MARK: - CBCentralManagerDelegate

extension BluetoothLink: CBCentralManagerDelegate {
    func centralManagerDidUpdateState(_ central: CBCentralManager) {
        switch central.state {
        case .poweredOn:
            if case .bluetoothOff = status { status = .disconnected }
            if case .unauthorized = status { status = .disconnected }
            beginScanIfPossible()
            if let peripheral, peripheral.state == .connected {
                peripheral.discoverServices(nil)
            } else {
                reconnectRemembered()
            }
        case .poweredOff:
            isScanning = false
            teardown()
            status = .bluetoothOff
        case .unauthorized:
            status = .unauthorized
        case .unsupported:
            status = .unsupported
        default:
            break
        }
    }

    func centralManager(_ central: CBCentralManager, willRestoreState dict: [String: Any]) {
        guard let restored = (dict[CBCentralManagerRestoredStatePeripheralsKey] as? [CBPeripheral])?.first else { return }
        adopt(restored)
        status = .connecting(displayName(of: restored))
    }

    func centralManager(_ central: CBCentralManager, didDiscover peripheral: CBPeripheral,
                        advertisementData: [String: Any], rssi RSSI: NSNumber) {
        let advertisedName = advertisementData[CBAdvertisementDataLocalNameKey] as? String
        guard let name = advertisedName ?? peripheral.name, !name.isEmpty else { return }
        let rssi = RSSI.intValue
        guard rssi < 0 else { return }  // 127 means "unavailable"
        known[peripheral.identifier] = peripheral
        let services = advertisementData[CBAdvertisementDataServiceUUIDsKey] as? [CBUUID] ?? []
        let upper = name.uppercased()
        let likely = services.contains(Self.hm10Service) || services.contains(Self.nusService)
            || Self.boardNameHints.contains { upper.contains($0) }
        let now = Date()
        if let index = devices.firstIndex(where: { $0.id == peripheral.identifier }) {
            guard now.timeIntervalSince(devices[index].lastSeen) > 1 else { return }
            devices[index].rssi = rssi
            devices[index].name = name
            devices[index].lastSeen = now
        } else {
            devices.append(DiscoveredDevice(id: peripheral.identifier, name: name, rssi: rssi, isLikelyBoard: likely, lastSeen: now))
        }
    }

    func centralManager(_ central: CBCentralManager, didConnect peripheral: CBPeripheral) {
        adopt(peripheral)
        framer.reset()
        peripheral.discoverServices(nil)
    }

    func centralManager(_ central: CBCentralManager, didFailToConnect peripheral: CBPeripheral, error: Error?) {
        teardown()
        if userDisconnected || rememberedDevice != peripheral.identifier {
            status = .disconnected
        } else {
            reconnectRemembered()
        }
    }

    func centralManager(_ central: CBCentralManager, didDisconnectPeripheral peripheral: CBPeripheral, error: Error?) {
        teardown()
        if userDisconnected || rememberedDevice != peripheral.identifier {
            status = .disconnected
        } else {
            reconnectRemembered()
        }
    }
}

// MARK: - CBPeripheralDelegate

extension BluetoothLink: CBPeripheralDelegate {
    func peripheral(_ peripheral: CBPeripheral, didDiscoverServices error: Error?) {
        let services = peripheral.services ?? []
        servicesLeft = services.count
        guard !services.isEmpty else {
            chooseCharacteristics(of: peripheral)
            return
        }
        services.forEach { peripheral.discoverCharacteristics(nil, for: $0) }
    }

    func peripheral(_ peripheral: CBPeripheral, didDiscoverCharacteristicsFor service: CBService, error: Error?) {
        servicesLeft -= 1
        if servicesLeft <= 0 { chooseCharacteristics(of: peripheral) }
    }

    func peripheral(_ peripheral: CBPeripheral, didUpdateNotificationStateFor characteristic: CBCharacteristic, error: Error?) {
        guard characteristic == notifyCharacteristic else { return }
        if error == nil, characteristic.isNotifying {
            didBecomeReady(peripheral)
        } else {
            central?.cancelPeripheralConnection(peripheral)
        }
    }

    func peripheral(_ peripheral: CBPeripheral, didUpdateValueFor characteristic: CBCharacteristic, error: Error?) {
        guard characteristic == notifyCharacteristic, let value = characteristic.value else { return }
        for line in framer.append(value) { onLine?(line) }
    }

    func peripheral(_ peripheral: CBPeripheral, didWriteValueFor characteristic: CBCharacteristic, error: Error?) {
        if !outbox.isEmpty { outbox.removeFirst() }
        flush()
    }

    func peripheralIsReady(toSendWriteWithoutResponse peripheral: CBPeripheral) {
        flush()
    }

    func peripheral(_ peripheral: CBPeripheral, didReadRSSI RSSI: NSNumber, error: Error?) {
        if error == nil { signal = RSSI.intValue }
    }

    func peripheralDidUpdateName(_ peripheral: CBPeripheral) {
        if let name = peripheral.name, status.isConnected {
            connectedName = name
            status = .connected(name)
        }
    }
}
