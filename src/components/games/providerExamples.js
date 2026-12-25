// Source examples share the same public parameters as the protocol reference.
export function providerExamples({
  platformGameId: id,
  authMode,
  verifyEndpoint: verify,
  ticketParam: param,
  launchUrl: url,
}) {
  const config = JSON.stringify({ platformGameId: id, authMode, ticketParam: param, launchUrl: url })
  const quoted = JSON.stringify(config)
  return {
    'Node.js': `import { createHmac, timingSafeEqual, randomUUID } from 'node:crypto'
const config = ${config}
const key = '<YOUR_PROVIDER_KEY>'
const secret = '<YOUR_PLATFORM_SECRET>'
const nonces = new Map(), players = new Map()
export async function verifyPlatform() {
  const res = await fetch('${verify}', {
    method: 'POST', redirect:'error',
    headers: { 'X-Linyan-Game-Id': config.platformGameId, 'X-Linyan-Platform-Secret': secret }
  })
  if (!res.ok) throw Error('verify')
}
export function accept(headers, raw) { // raw: Buffer
  const ts = headers['x-linyan-timestamp'], nonce = headers['x-linyan-nonce']
  const now = Math.floor(Date.now()/1000)
  if (headers['x-linyan-game-id'] !== config.platformGameId || !nonce ||
      !Number.isSafeInteger(Number(ts)) || Math.abs(now - Number(ts)) > 300) throw Error('timestamp')
  const hmac = config.authMode === 'HMAC_SHA256'
  const wanted = hmac ? 'v1=' + createHmac('sha256', key).update(ts+'.'+nonce+'.').update(raw).digest('hex') : 'Bearer '+key
  const given = Buffer.from(headers[hmac ? 'x-linyan-signature' : 'authorization'] || '')
  const expected = Buffer.from(wanted)
  if (given.length !== expected.length || !timingSafeEqual(expected,given)) throw Error('signature')
  for (const [n,end] of nonces) if (end < now) nonces.delete(n)
  if (nonces.has(nonce)) throw Error('replay')
  nonces.set(nonce,Number(ts)+300)
  const event = JSON.parse(raw)
  if (event.event === 'HANDSHAKE') return {ok:true}
  if (event.event !== 'PLAYER_LAUNCH' || !event.openId) throw Error('event')
  if (!players.has(event.openId)) players.set(event.openId,randomUUID())
  return players.get(event.openId)
}`,
    Java: `import static java.nio.charset.StandardCharsets.UTF_8;
import java.net.*;
import java.net.http.*;
import java.security.*;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.*;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import com.fasterxml.jackson.databind.ObjectMapper;
class Provider {
  static final String config = ${quoted};
  static final String id = "${id}", key = "<YOUR_PROVIDER_KEY>";
  static final Map<String,Long> seen = new ConcurrentHashMap<>();
  static final Map<String,String> players = new ConcurrentHashMap<>();
  static void verifyPlatform() throws Exception {
    var req = HttpRequest.newBuilder(URI.create("${verify}"))
      .header("X-Linyan-Game-Id",id).header("X-Linyan-Platform-Secret","<YOUR_PLATFORM_SECRET>")
      .POST(HttpRequest.BodyPublishers.noBody()).build();
    if (HttpClient.newHttpClient().send(req,HttpResponse.BodyHandlers.discarding()).statusCode()!=200)
      throw new SecurityException();
  }
  static String accept(HttpHeaders h, byte[] raw) throws Exception {
    String ts = h.firstValue("X-Linyan-Timestamp").orElseThrow();
    String nonce = h.firstValue("X-Linyan-Nonce").orElseThrow();
    long now = Instant.now().getEpochSecond(), time = Long.parseLong(ts);
    if (time < now-300 || time > now+300 || nonce.isBlank() ||
        !id.equals(h.firstValue("X-Linyan-Game-Id").orElse(""))) throw new SecurityException();
    Mac mac = Mac.getInstance("HmacSHA256");
    mac.init(new SecretKeySpec(key.getBytes(UTF_8),"HmacSHA256"));
    mac.update((ts+"."+nonce+".").getBytes(UTF_8));
    boolean sign = "${authMode}".equals("HMAC_SHA256");
    String expected = sign ? "v1="+HexFormat.of().formatHex(mac.doFinal(raw)) : "Bearer "+key;
    String given = h.firstValue(sign?"X-Linyan-Signature":"Authorization").orElseThrow();
    if (!MessageDigest.isEqual(expected.getBytes(UTF_8),given.getBytes(UTF_8))) throw new SecurityException();
    seen.entrySet().removeIf(e -> e.getValue()<now);
    if (seen.putIfAbsent(nonce,time+300)!=null) throw new SecurityException();
    var event = new ObjectMapper().readTree(raw);
    if ("HANDSHAKE".equals(event.path("event").asText())) return "HANDSHAKE";
    String open = event.path("openId").asText("");
    if (!"PLAYER_LAUNCH".equals(event.path("event").asText()) || open.isBlank()) throw new SecurityException();
    return players.computeIfAbsent(open,k -> UUID.randomUUID().toString());
  }
}`,
    Python: `import hashlib, hmac, json, threading, time, uuid, requests
cfg = json.loads(${quoted})
key = '<YOUR_PROVIDER_KEY>'
seen, players, lock = {}, {}, threading.Lock()
def verify_platform():
    response = requests.post('${verify}', timeout=5, allow_redirects=False, headers={
        'X-Linyan-Game-Id': cfg['platformGameId'], 'X-Linyan-Platform-Secret': '<YOUR_PLATFORM_SECRET>'})
    if response.status_code != 200:
        raise PermissionError()

def accept(headers, raw):
    ts, nonce = headers['X-Linyan-Timestamp'], headers['X-Linyan-Nonce']
    now = int(time.time())
    if not nonce or abs(now-int(ts)) > 300 or headers['X-Linyan-Game-Id'] != cfg['platformGameId']:
        raise PermissionError()
    sign = cfg['authMode'] == 'HMAC_SHA256'
    digest = hmac.new(key.encode(), (ts+'.'+nonce+'.').encode()+raw, hashlib.sha256)
    want = 'v1='+digest.hexdigest() if sign else 'Bearer '+key
    if not hmac.compare_digest(want, headers['X-Linyan-Signature' if sign else 'Authorization']):
        raise PermissionError()
    with lock:
        for n in [n for n,end in seen.items() if end < now]:
            del seen[n]
        if nonce in seen:
            raise PermissionError()
        seen[nonce] = int(ts)+300
        event = json.loads(raw)
        if event['event'] == 'HANDSHAKE':
            return {'ok': True}
        if event['event'] != 'PLAYER_LAUNCH' or not event['openId']:
            raise ValueError()
        return players.setdefault(event['openId'], str(uuid.uuid4()))`,
    Go: `package provider
import (
 "crypto/hmac"
 "crypto/sha256"
 "crypto/rand"
 "encoding/hex"
 "encoding/json"
 "errors"
 "net/http"
 "strconv"
 "sync"
 "time"
)
const config = ${quoted}
const id, key = "${id}", "<YOUR_PROVIDER_KEY>"
var seen = map[string]int64{}
var players = map[string]string{}
var mu sync.Mutex
var denied = errors.New("unauthorized")
func VerifyPlatform() error {
 req, err := http.NewRequest("POST","${verify}",nil)
 if err != nil { return err }
 req.Header.Set("X-Linyan-Game-Id",id)
 req.Header.Set("X-Linyan-Platform-Secret","<YOUR_PLATFORM_SECRET>")
 c := http.Client{Timeout:5*time.Second, CheckRedirect:func(*http.Request,[]*http.Request) error{return http.ErrUseLastResponse}}
 res, err := c.Do(req)
 if err != nil { return err }
 defer res.Body.Close()
 if res.StatusCode != 200 { return denied }
 return nil
}
func Accept(h http.Header, raw []byte) (string,error) {
 ts, nonce := h.Get("X-Linyan-Timestamp"), h.Get("X-Linyan-Nonce")
 n, err := strconv.ParseInt(ts,10,64)
 now := time.Now().Unix()
 if err != nil || n<now-300 || n>now+300 || nonce=="" || h.Get("X-Linyan-Game-Id")!=id { return "",denied }
 mac := hmac.New(sha256.New,[]byte(key))
 mac.Write([]byte(ts+"."+nonce+".")); mac.Write(raw)
 want, got := "v1="+hex.EncodeToString(mac.Sum(nil)), h.Get("X-Linyan-Signature")
 if "${authMode}"=="BEARER_KEY" { want,got="Bearer "+key,h.Get("Authorization") }
 if !hmac.Equal([]byte(want),[]byte(got)) { return "",denied }
 mu.Lock()
 defer mu.Unlock()
 for k,end := range seen { if end<now {delete(seen,k)} }
 if _,ok := seen[nonce]; ok {return "",denied}
 seen[nonce]=n+300
 var e struct {Event, OpenId string}
 if json.Unmarshal(raw,&e)!=nil {return "",denied}
 if e.Event=="HANDSHAKE" {return e.Event,nil}
 if e.Event!="PLAYER_LAUNCH" || e.OpenId=="" {return "",denied}
 if _,ok := players[e.OpenId]; !ok {
   b:=make([]byte,16)
   if _,err=rand.Read(b); err!=nil {return "",err}
   players[e.OpenId]=hex.EncodeToString(b)
 }
 return players[e.OpenId],nil
}`,
  }
}
