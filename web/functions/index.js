'use strict';

const { onRequest } = require('firebase-functions/v2/https');
const logger = require('firebase-functions/logger');
const { initializeApp } = require('firebase-admin/app');
const { getAuth } = require('firebase-admin/auth');
const { createGate } = require('./gate');

initializeApp();

const gate = createGate(getAuth(), (level, message, fields) => logger[level](message, fields));

/** Everything on chalra-fitter.web.app is served through this; see gate.js. */
exports.fitterWeb = onRequest(
  {
    region: 'asia-south1',
    // Hosting calls it anonymously; the gate does the authentication.
    invoker: 'public',
    serviceAccount: 'fitter-web-gate@fit-app-319912.iam.gserviceaccount.com',
    memory: '256MiB',
    maxInstances: 2,
    concurrency: 20,
    timeoutSeconds: 30,
  },
  (req, res) => gate(req, res),
);
