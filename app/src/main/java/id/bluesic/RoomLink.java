package id.bluesic;

import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.Base64;
import java.util.regex.*;
import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/** LAN-only, authenticated snapshots. No audio, files, account data or playback URLs. */
final class RoomLink implements Closeable {
  private static final SecureRandom RANDOM = new SecureRandom();
  private static final Pattern CODE = Pattern.compile(
      "BLU4-([0-9.]{7,15}):([0-9]{4,5}):([A-Za-z0-9_-]{22})(?![A-Za-z0-9_-])");
  private final DatagramSocket socket;
  private final SecretKeySpec key;
  private final byte[] secret;
  volatile String snapshot = "";
  volatile boolean closed;

  RoomLink(InetAddress address, String invite, int prefix) throws Exception {
    byte[] bytes = new byte[16];
    InetSocketAddress peer = null;
    if (invite == null) RANDOM.nextBytes(bytes);
    else {
      Matcher match = CODE.matcher(invite);
      if (!match.find()) throw new IOException("Kode tidak valid");
      InetAddress ip = InetAddress.getByName(match.group(1));
      int port = Integer.parseInt(match.group(2));
      if (!ip.getHostAddress().equals(match.group(1)) || port < 1024 || port > 65535
          || !sameNetwork(address, ip, prefix)) throw new IOException("Periksa jaringan Wi-Fi");
      peer = new InetSocketAddress(ip, port);
      bytes = Base64.getUrlDecoder().decode(match.group(3));
    }
    secret = bytes;
    key = new SecretKeySpec(bytes, "AES");
    socket = new DatagramSocket(new InetSocketAddress(address, 0));
    if (peer != null) {
      socket.setSoTimeout(1300);
      socket.connect(peer);
    }
  }

  private static boolean sameNetwork(InetAddress local, InetAddress host, int prefix) {
    if (!(host instanceof Inet4Address) || prefix < 1 || prefix > 32) return false;
    byte[] a = local.getAddress(), b = host.getAddress();
    for (int bit = 0; bit < prefix; bit++)
      if (((a[bit/8] ^ b[bit/8]) & (128 >> (bit%8))) != 0) return false;
    return !host.isMulticastAddress() && !host.isAnyLocalAddress();
  }

  String invite() {
    return "BLU4-" + socket.getLocalAddress().getHostAddress() + ":" + socket.getLocalPort()
        + ":" + Base64.getUrlEncoder().withoutPadding().encodeToString(secret);
  }

  private byte[] seal(byte[] data, byte[] context) throws Exception {
    Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
    cipher.init(Cipher.ENCRYPT_MODE, key);
    cipher.updateAAD(context);
    byte[] iv = cipher.getIV();
    byte[] body = cipher.doFinal(data);
    if (iv.length != 12 || body.length > 4000) throw new IOException();
    byte[] packet = Arrays.copyOf(iv, iv.length + body.length);
    System.arraycopy(body, 0, packet, iv.length, body.length);
    return packet;
  }

  private byte[] open(DatagramPacket packet, byte[] context) throws Exception {
    if (packet.getLength() < 28) throw new IOException();
    Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
    cipher.init(Cipher.DECRYPT_MODE, key, new GCMParameterSpec(128, packet.getData(), 0, 12));
    cipher.updateAAD(context);
    return cipher.doFinal(packet.getData(), 12, packet.getLength() - 12);
  }

  void serve() throws IOException {
    while (!closed) {
      DatagramPacket request = new DatagramPacket(new byte[64], 64);
      socket.receive(request);
      if (request.getLength() != 28) continue;
      try {
        open(request, new byte[0]);
        byte[] reply = seal(snapshot.getBytes(StandardCharsets.UTF_8),
            Arrays.copyOf(request.getData(), request.getLength()));
        socket.send(new DatagramPacket(reply, reply.length, request.getSocketAddress()));
      } catch (Exception ignored) { /* Ignore invalid or stale packets. */ }
    }
  }

  String poll() throws Exception {
    byte[] request = seal(new byte[0], new byte[0]);
    socket.send(new DatagramPacket(request, request.length, socket.getRemoteSocketAddress()));
    DatagramPacket reply = new DatagramPacket(new byte[4096], 4096);
    socket.receive(reply);
    return new String(open(reply, request), StandardCharsets.UTF_8);
  }

  @Override public void close() { closed = true; socket.close(); }
}
