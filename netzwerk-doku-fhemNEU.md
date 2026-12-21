# Netzwerk-Dokumentation fhemNEU (192.168.3.19)

Stand: 2026-10-16. Gelesen per SSH als `readonly`, ohne root. Firewall/NAT war damit nicht einsehbar.
System: Debian 11 (bullseye), Interface `enp4s0`.

## Überblick

Der Server ist DHCP-Server, DNS-Server und Router für drei Netze. Er hängt mit einem einzigen Kabel (`enp4s0`) im Netz. Die VLANs 20 und 30 laufen als getaggte Sub-Interfaces auf diesem Kabel.

| Netz | Interface | IP des Servers | DHCP-Bereich | Gateway für Clients |
|---|---|---|---|---|
| 192.168.3.0/24 (Hauptnetz) | `enp4s0` | 192.168.3.19 | .75 – .115 | 192.168.3.2 (Router) |
| 192.168.20.0/24 (VLAN 20) | `vlan20` | 192.168.20.19 | .100 – .199 | 192.168.20.19 (dieser Server) |
| 192.168.30.0/24 (VLAN 30) | `vlan30` | 192.168.30.19 | .100 – .199 | 192.168.30.19 (dieser Server) |

- Router/Gateway des Hauptnetzes, NTP und Upstream-DNS: **192.168.3.2**.
- Der Server leitet Pakete zwischen den Netzen weiter (`net.ipv4.ip_forward=1` in `/etc/sysctl.conf`). IPv6 ist abgeschaltet.
- Zusätzlich gibt es ein VPN-Interface `tun0` (10.8.0.13) mit Route `172.16.1.0/24` über 10.8.0.1. Wo es konfiguriert ist, habe ich nicht geprüft.

## Wer macht was

- **isc-dhcp-server** vergibt IP-Adressen (DHCP), für alle drei Netze. Er lauscht auf `enp4s0 vlan20 vlan30`.
- **dnsmasq** macht nur DNS, kein DHCP. Er löst die lokalen Namen (`<name>.home`) auf und leitet alles andere an 192.168.3.2 weiter.
- Der Server selbst nutzt dnsmasq als Resolver (`/etc/resolv.conf` zeigt auf 127.0.0.1).
- Alle drei Dienste sind per `systemctl enable` für den Boot aktiviert.

## Dateien

| Datei | Zweck |
|---|---|
| `/etc/network/interfaces` | IPs von `enp4s0`, `vlan20`, `vlan30` |
| `/etc/default/isc-dhcp-server` | Auf welchen Interfaces DHCP läuft (`INTERFACESv4`) |
| `/etc/dhcp/dhcpd.conf` | Subnetze, Bereiche, feste Leases (`host`-Einträge) |
| `/etc/dnsmasq.d/local-dns.conf` | DNS-Einstellungen, Interfaces, Upstream |
| `/etc/dnsmasq.d/hosts/dhcpd-hosts` | Name-zu-IP-Liste für lokales DNS (73 Zeilen) |
| `/etc/sysctl.conf` | `ip_forward`, IPv6 aus |

### VLANs (`/etc/network/interfaces`)

```
auto vlan20
iface vlan20 inet static
    address 192.168.20.19/24
    vlan-raw-device enp4s0
```

`vlan30` ist gleich aufgebaut mit 192.168.30.19/24. Die VLAN-ID wird aus dem Namen gelesen: `vlan20` ist VLAN 20.
Das Paket `vlan` muss installiert sein.

### dnsmasq (`/etc/dnsmasq.d/local-dns.conf`)

- `domain=home` und `local=/home/`: lokale Domain, wird nicht nach außen gefragt.
- `addn-hosts=/etc/dnsmasq.d/hosts/dhcpd-hosts`: die Namensliste.
- `server=192.168.3.2`: Upstream-DNS.
- `interface=enp4s0/vlan20/vlan30` plus `bind-interfaces`: dnsmasq startet nur, wenn alle drei Interfaces existieren.

### DHCP (`/etc/dhcp/dhcpd.conf`)

- Globale Optionen, danach je ein `subnet`-Block pro Netz.
- Feste Adressen stehen als `host`-Einträge mit MAC und `fixed-address`, teils in einer `group`.
- Das Hauptnetz verteilt als DNS-Server 192.168.3.19 (diesen Server), die VLANs ihre jeweilige Server-IP.
- Lease-Zeit 600 s, maximal 7200 s. Offene Leases stehen in `/var/lib/dhcp/dhcpd.leases`.

### Drosselung von VLAN 30 (`throttle-vlan30`)

VLAN 30 wird absichtlich ausgebremst, um ein langsames, wackeliges Netz zu simulieren. Das macht `tc` (traffic control) auf dem Interface `vlan30`:

- Skript: `/usr/local/sbin/throttle-vlan30.sh`
- Unit: `/etc/systemd/system/throttle-vlan30.service` (`Type=oneshot`, `RemainAfterExit`, beim Boot aktiviert, startet nach `network-online.target`)

Was das Skript einrichtet (auf dem ausgehenden Verkehr zu den VLAN-30-Clients):

```
tc qdisc add dev vlan30 root handle 1: htb default 30
tc class add dev vlan30 parent 1: classid 1:30 htb rate 256kbit ceil 256kbit
tc qdisc add dev vlan30 parent 1:30 handle 30: netem delay 400ms 100ms distribution normal
```

Das ergibt 256 kbit/s und 400 ms Verzögerung mit ±100 ms Schwankung (Normalverteilung). Beim Start wird eine vorhandene Regel zuerst gelöscht, beim Stoppen ebenfalls.

Befehle:
```
systemctl restart throttle-vlan30      # Drosselung (neu) setzen
systemctl stop throttle-vlan30         # Drosselung aufheben
tc qdisc show dev vlan30               # Prüfen: muss htb und netem zeigen
```

Zum Ändern der Werte das Skript bearbeiten (`rate`/`ceil` für die Bandbreite, `delay` für die Latenz) und den Dienst neu starten.

**Stand 2026-10-16:** Der Dienst war nach dem Neustart `failed`, weil `vlan30` beim Boot noch nicht existierte (siehe Fallstricke). `tc qdisc show dev vlan30` zeigte nur `noqueue`, die Drosselung war also nicht aktiv. Mit `systemctl restart throttle-vlan30` wird sie gesetzt.

## Typische Aufgaben

**Feste IP für ein Gerät:**
1. Eintrag in `/etc/dhcp/dhcpd.conf` ergänzen:
   ```
   host MeinGeraet { hardware ethernet AA:BB:CC:DD:EE:FF; fixed-address 192.168.3.xxx; }
   ```
2. Passende Zeile in `/etc/dnsmasq.d/hosts/dhcpd-hosts` ergänzen: `192.168.3.xxx meingeraet.home meingeraet`.
3. Prüfen und neu starten:
   ```
   dhcpd -t -cf /etc/dhcp/dhcpd.conf
   systemctl restart isc-dhcp-server dnsmasq
   ```

**Neues VLAN:** Block in `/etc/network/interfaces`, Interface in `/etc/default/isc-dhcp-server` und `local-dns.conf`, `subnet` in `dhcpd.conf`, dann `ifup vlanNN` und beide Dienste neu starten. Das VLAN muss auch am Switch/Access-Point getaggt sein.

**Status prüfen:**
```
ip -br addr
systemctl status dnsmasq isc-dhcp-server
journalctl -u dnsmasq -u isc-dhcp-server -n 30
```

## Fallstricke

- **Interface-Namen ohne Punkt:** `vlan.20` lässt sich mit `ifup` nicht anlegen (Fehler `id is invalid`). Der Name muss `vlan20` oder `enp4s0.20` lauten.
- **Keine Backups in `/etc/dnsmasq.d/`:** dnsmasq liest dort jede Datei, auch `*.bak`. Backups gehören nach `/root/`.
- **Drosselung nach dem Boot prüfen:** `throttle-vlan30` scheitert, wenn `vlan30` noch fehlt. Nach einem Reboot kontrollieren, ob `tc qdisc show dev vlan30` den Eintrag `htb` zeigt. Um das robuster zu machen, kann man in der Unit `After=networking.service` ergänzen.
- **Start-Abhängigkeit:** dnsmasq startet nicht, wenn eines der Interfaces fehlt. Fällt `networking` aus, fällt damit auch die DNS-Auflösung des Servers aus.

## Auffälligkeiten in `dhcpd.conf` (zum Aufräumen)

`dhcpd -t` meldet keinen Fehler, die Datei ist gültig. Das Folgende ist trotzdem fragwürdig:

- **Doppelte MAC/IP:** `U7In-Wall` und `AP-WZ` (MAC 90:41:B2:1E:43:29, IP .10). `K2Plus` und `3D-Drucker` (MAC A2:9B:0D:13:B5:DE, IPs .65 und .85). `Rauchmelder-GW` und `rauchmelder-gw` (MAC 28:05:A5:46:8B:4C, IPs 192.168.179.2 und .27).
- **Leere MAC:** `Switch-Technikraum` hat `hardware ethernet;` ohne Adresse und dieselbe IP .10 wie `AP-WZ`.
- **Adresse außerhalb der Netze:** 192.168.179.2 gehört zu keinem Subnetz.
- **Domain uneinheitlich:** DHCP verteilt `klinki.com`, dnsmasq bedient `home`.
- **Zwei Listen:** `dhcpd-hosts` (DNS) und `dhcpd.conf` (DHCP) werden anscheinend getrennt gepflegt. Die DNS-Datei stammt vom 2. Juli und ist wohl nicht mehr aktuell. Eine automatische Erzeugung habe ich nicht gefunden.

## Nicht geprüft

- Firewall- und NAT-Regeln (ohne root nicht lesbar).
- Ob der Router 192.168.3.2 eine Route in die Netze 192.168.20.0/24 und 192.168.30.0/24 über 192.168.3.19 hat. Ohne diese Route erreichen die VLAN-Clients das Internet nicht.
- OpenVPN-Konfiguration für `tun0`.
