const express = require('express');
const cors = require('cors');
const { AccessToken } = require('livekit-server-sdk');

const app = express();
app.use(cors());
app.use(express.json());

const LIVEKIT_URL = process.env.LIVEKIT_URL || 'wss://your-project.livekit.cloud';
const API_KEY = process.env.LIVEKIT_API_KEY || 'your_api_key';
const API_SECRET = process.env.LIVEKIT_API_SECRET || 'your_api_secret';

app.post('/token', async (req, res) => {
  const { roomName = 'ops-channel-1', identity } = req.body;
  if (!identity) {
    return res.status(400).json({ error: 'identity is required' });
  }

  const at = new AccessToken(API_KEY, API_SECRET, {
    identity,
    ttl: '2h',
  });

  at.addGrant({
    room: roomName,
    roomJoin: true,
    canPublish: true,
    canSubscribe: true,
    canPublishData: true,
  });

  const token = await at.toJwt();
  res.json({ url: LIVEKIT_URL, token });
});

const PORT = process.env.PORT || 8080;
app.listen(PORT, () => console.log(`PTT Token Server running on :${PORT}`));
