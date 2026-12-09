const express = require('express');
const cors = require('cors');
const helmet = require('helmet');
const { initDb } = require('./db');
const { proxyTrustSetting } = require('./config/proxy');


const authRoutes = require('./routes/auth');
const prayerRoutes = require('./routes/prayers');
const campusRoutes = require('./routes/campuses');
const syncRoutes = require('./routes/sync');
const communityRoutes = require('./routes/community');
const membershipRoutes = require('./routes/membership');
const adminMembershipRoutes = require('./routes/adminMembership');
const privacyRoutes = require('./routes/privacy');
const aiRoutes = require('./routes/ai');
const { startErasureUploadCleanupWorker } = require('./privacy/erasureUploadCleanup');
const { startPilotInvitationCleanupWorker } = require('./pilotRegistration');

const app = express();
app.set('trust proxy', proxyTrustSetting(process.env.TRUST_PROXY_HOPS));
const PORT = process.env.PORT || 3000;

function resolveBindAddress(address = process.env.BIND_ADDRESS) {
  if (!address) return '127.0.0.1';
  if (address !== '127.0.0.1') {
    throw new Error('BIND_ADDRESS must be 127.0.0.1 for the private API listener.');
  }
  return address;
}

// Security headers and CORS (plan 3.5 / audit S-02, S-03).
// The mobile client does not need CORS. Browser origins are allowed only when listed in ALLOWED_ORIGINS.
app.disable('x-powered-by');
app.use(helmet({
  contentSecurityPolicy: { directives: { defaultSrc: ["'none'"], frameAncestors: ["'none'"] } },
  crossOriginResourcePolicy: { policy: 'same-origin' },
  referrerPolicy: { policy: 'no-referrer' }
}));
const allowedOrigins = String(process.env.ALLOWED_ORIGINS || '').split(',').map(o => o.trim()).filter(Boolean);
app.use(cors({ origin: allowedOrigins.length ? allowedOrigins : false }));
// Global limit for the whole API (plan 3.5). Per-route limits are stricter where needed.
app.use('/api', require('express-rate-limit').rateLimit({ windowMs: 60 * 1000, limit: 1000, standardHeaders: 'draft-7', legacyHeaders: false, message: { error: 'Too many requests. Please slow down.' } }));
app.use('/api/ai', aiRoutes);
// Default JSON body limit is 100 KB. Only the media upload route accepts larger bodies (see below).
app.use((req, res, next) => (req.path === '/api/community/media/upload' ? express.json({ limit: '15mb' })(req, res, next) : next()));
app.use(express.json({ limit: '100kb' }));

// Attachment authorization is evaluated against its current post/chat scope.
app.get('/uploads/:filename', communityRoutes.serveMedia);

// Request logger
app.use((req, res, next) => {
  const start = Date.now();
  res.on('finish', () => {
    const duration = Date.now() - start;
    console.log(`[${new Date().toISOString()}] ${req.method} ${res.statusCode} ${duration}ms`);
  });
  next();
});

// Health check
app.get('/api/health', (req, res) => {
  res.json({
    status: 'healthy',
    church: 'Perazim Mission Church',
    version: '1.0.0',
    timestamp: Date.now()
  });
});

// Mount modular routes
app.use('/api/auth', authRoutes);
app.use('/api/privacy', privacyRoutes);
app.use('/api/prayers', prayerRoutes);
app.use('/api/campuses', campusRoutes);
app.use('/api/sync', syncRoutes);
app.use('/api/community', communityRoutes);
app.use('/api/classroom-calls', require('./routes/classroomCalls'));
app.use('/api/media', require('./routes/mediaFeed').createMediaFeedRouter());
app.use('/api/games', require('./routes/games'));
app.use('/api', membershipRoutes);
app.use('/api/admin', adminMembershipRoutes);
app.use('/api/admin/ai-sources', require('./routes/knowledgeGovernance'));

// Global error handler
app.use((err, req, res, next) => {
  console.error('Unhandled server error');
  res.status(500).json({ error: 'Internal server error' });
});

// Validate startup configuration
function validateStartup() {
  const isProd = process.env.NODE_ENV === 'production';
  const secret = process.env.JWT_SECRET;
  if (isProd) {
    if (!secret) {
      const err = new Error('FATAL: A secure JWT_SECRET environment variable is strictly required in production mode. Refusing to boot.');
      console.error('Server shutdown error');
      process.exit(1);
      throw err;
    }
    if (secret.length < 32 || secret === 'perazim-secret-key-2026') {
      const err = new Error('FATAL: JWT_SECRET in production must be at least 32 characters and cannot use default placeholders.');
      console.error('Server startup error');
      process.exit(1);
      throw err;
    }
  }
}

// Immediate evaluation in production
if (process.env.NODE_ENV === 'production') {
  validateStartup();
}

async function startServer() {
  validateStartup();
  const bindAddress = resolveBindAddress();
  try {
    await initDb();
  } catch (err) {
    console.error('FATAL: Database connection failed. Ensure PostgreSQL is running and DATABASE_URL is valid, or explicitly enable local in-memory fallback.');
    process.exit(1);
    throw err;
  }
  const erasureCleanupWorker = startErasureUploadCleanupWorker();
  const invitationCleanupWorker = startPilotInvitationCleanupWorker();
  return new Promise((resolve, reject) => {
    const server = app.listen(PORT, bindAddress, () => {
      console.log(`🚀 Perazim Church Server listening on port ${PORT}`);
      server.on('close', () => {
        erasureCleanupWorker.stop();
        invitationCleanupWorker.stop();
      });
      resolve(server);
    });
    server.on('error', error => {
      erasureCleanupWorker.stop();
      invitationCleanupWorker.stop();
      reject(error);
    });
  });
}

if (require.main === module) {
  startServer();
}

module.exports = { app, startServer, validateStartup, resolveBindAddress };
