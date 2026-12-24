/**
 * One-time additive Firestore backfill for project diesel-monitor-a8915.
 *
 * SAFETY GUARANTEES:
 * - Uses built-in Google Cloud Shell credentials (Application Default Credentials).
 *   No service account key files are created or required.
 * - Dry run is the DEFAULT. No Firestore documents are modified unless you pass --apply.
 * - Saves a full JSON backup of all 7 collections (users, buses, diesel_entries,
 *   audit_logs, fuel_types, companies, app_config) BEFORE doing any writes.
 * - ONLY ADDS { companyCode: "default" } to documents in the 5 data collections
 *   where the `companyCode` field does not exist.
 * - Never deletes, overwrites, moves, or modifies any other field or document.
 * - Skips any document that already has a `companyCode` field (safe to run twice).
 * - Uses small batches (100 docs per batch) with clean error handling and a summary.
 *
 * Usage in Google Cloud Shell:
 *   node backfill-company-code.js            # Dry run + full JSON backup (NO writes)
 *   node backfill-company-code.js --apply    # Full JSON backup + apply additive updates
 */

'use strict';

const fs = require('fs');
const path = require('path');
const admin = require('firebase-admin');

const DEFAULT_PROJECT_ID = 'diesel-monitor-a8915';
const TARGET_COLLECTIONS = [
  'users',
  'buses',
  'diesel_entries',
  'audit_logs',
  'fuel_types',
];
const BACKUP_EXTRA_COLLECTIONS = ['companies', 'app_config'];
const ALL_BACKUP_COLLECTIONS = [...TARGET_COLLECTIONS, ...BACKUP_EXTRA_COLLECTIONS];
const BATCH_SIZE = 100;
const DEFAULT_COMPANY_CODE = 'default';

function parseArgs(argv) {
  const args = argv.slice(2);
  let apply = false;
  let projectId = DEFAULT_PROJECT_ID;
  let backupDir = process.cwd();

  for (const arg of args) {
    if (arg === '--apply') {
      apply = true;
    } else if (arg.startsWith('--project=')) {
      projectId = arg.slice('--project='.length).trim();
    } else if (arg.startsWith('--backup-dir=')) {
      backupDir = path.resolve(arg.slice('--backup-dir='.length).trim());
    } else if (arg === '--help' || arg === '-h') {
      printUsage();
      process.exit(0);
    } else {
      console.error(`Unknown flag: ${arg}`);
      printUsage();
      process.exit(1);
    }
  }

  return { apply, projectId, backupDir };
}

function printUsage() {
  console.log(`
Usage:
  node backfill-company-code.js             Dry run + full JSON backup (default, NO writes)
  node backfill-company-code.js --apply     Full JSON backup + add companyCode: "default"

Optional flags:
  --project=ID       Override project ID (default: ${DEFAULT_PROJECT_ID})
  --backup-dir=PATH  Folder where the backup JSON is saved (default: current folder)
  --help             Show this message
`);
}

/**
 * Converts Firestore special types into JSON-safe objects so the backup
 * preserves exact timestamps, geo points, references, and binary data.
 */
function serializeValue(value) {
  if (value === null || value === undefined) return value;
  if (typeof value === 'boolean' || typeof value === 'number' || typeof value === 'string') {
    return value;
  }
  if (Array.isArray(value)) {
    return value.map(serializeValue);
  }
  // Firestore Timestamp
  if (typeof value.toDate === 'function' && typeof value.seconds === 'number') {
    return {
      __type: 'timestamp',
      iso: value.toDate().toISOString(),
      seconds: value.seconds,
      nanoseconds: value.nanoseconds,
    };
  }
  // Firestore GeoPoint
  if (typeof value.latitude === 'number' && typeof value.longitude === 'number' && value.constructor?.name === 'GeoPoint') {
    return {
      __type: 'geopoint',
      latitude: value.latitude,
      longitude: value.longitude,
    };
  }
  // Firestore DocumentReference
  if (typeof value.path === 'string' && typeof value.firestore === 'object') {
    return {
      __type: 'reference',
      path: value.path,
    };
  }
  // Binary / Uint8Array / Buffer
  if (Buffer.isBuffer(value) || value instanceof Uint8Array) {
    return {
      __type: 'bytes',
      base64: Buffer.from(value).toString('base64'),
    };
  }
  if (typeof value === 'object') {
    const out = {};
    for (const [k, v] of Object.entries(value)) {
      out[k] = serializeValue(v);
    }
    return out;
  }
  return String(value);
}

function makeBackupFilename(projectId) {
  const stamp = new Date().toISOString().replace(/[:.]/g, '-');
  return `firestore-backup-${projectId}-${stamp}.json`;
}

function isFatalAuthError(err) {
  const code = err?.code;
  const msg = String(err?.message || '').toLowerCase();
  return (
    code === 7 || // PERMISSION_DENIED
    code === 16 || // UNAUTHENTICATED
    msg.includes('permission denied') ||
    msg.includes('insufficient authentication') ||
    msg.includes('could not load the default credentials')
  );
}

async function readAllCollections(db) {
  const snapshotsByCollection = {};
  for (const name of ALL_BACKUP_COLLECTIONS) {
    process.stdout.write(`Reading collection "${name}"... `);
    const snap = await db.collection(name).get();
    snapshotsByCollection[name] = snap.docs;
    console.log(`${snap.size} document(s)`);
  }
  return snapshotsByCollection;
}

function writeBackupFile(projectId, backupDir, snapshotsByCollection) {
  if (!fs.existsSync(backupDir)) {
    fs.mkdirSync(backupDir, { recursive: true });
  }

  const backupPayload = {
    projectId,
    createdAt: new Date().toISOString(),
    collections: {},
    counts: {},
  };

  for (const name of ALL_BACKUP_COLLECTIONS) {
    const docs = snapshotsByCollection[name] || [];
    backupPayload.counts[name] = docs.length;
    backupPayload.collections[name] = {};
    for (const docSnap of docs) {
      backupPayload.collections[name][docSnap.id] = serializeValue(docSnap.data());
    }
  }

  const filePath = path.join(backupDir, makeBackupFilename(projectId));
  fs.writeFileSync(filePath, JSON.stringify(backupPayload, null, 2), 'utf8');

  const stats = fs.statSync(filePath);
  if (!stats.isFile() || stats.size === 0) {
    throw new Error(`Backup file verification failed: ${filePath}`);
  }
  return { filePath, bytes: stats.size };
}

function analyzeCollection(docs) {
  const toUpdate = [];
  let alreadyHasCompanyCode = 0;
  const emptyOrNullWarnings = [];

  for (const docSnap of docs) {
    const data = docSnap.data() || {};
    const hasOwn = Object.prototype.hasOwnProperty.call(data, 'companyCode') && data.companyCode !== undefined;

    if (!hasOwn) {
      toUpdate.push(docSnap);
    } else if (data.companyCode === null || (typeof data.companyCode === 'string' && data.companyCode.trim() === '')) {
      emptyOrNullWarnings.push(docSnap.id);
    } else {
      alreadyHasCompanyCode += 1;
    }
  }

  return { toUpdate, alreadyHasCompanyCode, emptyOrNullWarnings };
}

async function applyUpdatesForCollection(db, collectionName, docsToUpdate) {
  let updated = 0;
  let skippedConcurrently = 0;
  let failed = 0;
  const errors = [];

  for (let i = 0; i < docsToUpdate.length; i += BATCH_SIZE) {
    const chunk = docsToUpdate.slice(i, i + BATCH_SIZE);
    const batchNum = Math.floor(i / BATCH_SIZE) + 1;
    const totalBatches = Math.ceil(docsToUpdate.length / BATCH_SIZE);
    const batch = db.batch();

    for (const docSnap of chunk) {
      // update() ONLY adds companyCode and never touches any other field.
      // The lastUpdateTime precondition prevents overwriting concurrent changes.
      batch.update(
        docSnap.ref,
        { companyCode: DEFAULT_COMPANY_CODE },
        { lastUpdateTime: docSnap.updateTime }
      );
    }

    try {
      await batch.commit();
      updated += chunk.length;
      console.log(`  [${collectionName}] Batch ${batchNum}/${totalBatches}: updated ${chunk.length} doc(s).`);
    } catch (batchErr) {
      if (isFatalAuthError(batchErr)) {
        failed += docsToUpdate.length - i;
        errors.push(`Batch ${batchNum}/${totalBatches} aborted (auth/permission): ${batchErr.message}`);
        console.error(`  [${collectionName}] FATAL error on batch ${batchNum}: ${batchErr.message}`);
        break;
      }

      // If a batch hit a precondition/single-doc conflict, safely retry doc-by-doc
      console.warn(`  [${collectionName}] Batch ${batchNum}/${totalBatches} failed (${batchErr.message}). Checking docs individually...`);
      for (const docSnap of chunk) {
        try {
          const freshSnap = await docSnap.ref.get();
          if (!freshSnap.exists) {
            skippedConcurrently += 1;
            continue;
          }
          const freshData = freshSnap.data() || {};
          if (Object.prototype.hasOwnProperty.call(freshData, 'companyCode') && freshData.companyCode !== undefined) {
            skippedConcurrently += 1;
            continue;
          }
          await docSnap.ref.update(
            { companyCode: DEFAULT_COMPANY_CODE },
            { lastUpdateTime: freshSnap.updateTime }
          );
          updated += 1;
        } catch (docErr) {
          failed += 1;
          const msg = `${collectionName}/${docSnap.id}: ${docErr.message}`;
          errors.push(msg);
          console.error(`    Failed ${msg}`);
        }
      }
    }
  }

  return { updated, skippedConcurrently, failed, errors };
}

function printSummary(modeLabel, backupInfo, rows) {
  console.log('\n============================================================');
  console.log(`SUMMARY (${modeLabel})`);
  console.log('============================================================');
  if (backupInfo) {
    console.log(`Backup saved : ${backupInfo.filePath} (${backupInfo.bytes.toLocaleString()} bytes)`);
  }
  console.log('------------------------------------------------------------');
  console.log(
    'Collection'.padEnd(18) +
    'Total'.padStart(7) +
    (modeLabel === 'APPLY' ? 'Updated' : 'WouldAdd').padStart(10) +
    'Skipped'.padStart(9) +
    'WarnNull'.padStart(10) +
    'Failed'.padStart(8)
  );
  console.log('------------------------------------------------------------');

  let sumTotal = 0;
  let sumAction = 0;
  let sumSkipped = 0;
  let sumWarn = 0;
  let sumFailed = 0;

  for (const r of rows) {
    sumTotal += r.total;
    sumAction += r.actionCount;
    sumSkipped += r.skipped;
    sumWarn += r.warnNull;
    sumFailed += r.failed;
    console.log(
      r.name.padEnd(18) +
      String(r.total).padStart(7) +
      String(r.actionCount).padStart(10) +
      String(r.skipped).padStart(9) +
      String(r.warnNull).padStart(10) +
      String(r.failed).padStart(8)
    );
  }

  console.log('------------------------------------------------------------');
  console.log(
    'TOTAL'.padEnd(18) +
    String(sumTotal).padStart(7) +
    String(sumAction).padStart(10) +
    String(sumSkipped).padStart(9) +
    String(sumWarn).padStart(10) +
    String(sumFailed).padStart(8)
  );
  console.log('============================================================\n');
}

async function main() {
  const { apply, projectId, backupDir } = parseArgs(process.argv);
  const modeLabel = apply ? 'APPLY' : 'DRY RUN';

  console.log(`\nMode       : ${modeLabel}${apply ? ' (will write companyCode: "default")' : ' (no writes will be made)'}`);
  console.log(`Project ID : ${projectId}`);
  console.log(`Batch size : ${BATCH_SIZE}`);
  console.log(`Backup dir : ${backupDir}\n`);

  // Built-in Google Cloud Shell credentials (no service account key file)
  admin.initializeApp({
    credential: admin.credential.applicationDefault(),
    projectId,
  });

  const db = admin.firestore();

  // Step 1: Read all 7 collections
  let snapshotsByCollection;
  try {
    snapshotsByCollection = await readAllCollections(db);
  } catch (err) {
    console.error('\nFailed to read Firestore:', err.message);
    console.error('Make sure Cloud Shell is set to the right project:');
    console.error(`  gcloud config set project ${projectId}`);
    console.error('And if credentials are missing, run:');
    console.error('  gcloud auth application-default login');
    process.exit(1);
  }

  // Step 2: Save and verify full JSON backup BEFORE any writes
  let backupInfo;
  try {
    backupInfo = writeBackupFile(projectId, backupDir, snapshotsByCollection);
    console.log(`\nFull backup saved: ${backupInfo.filePath} (${backupInfo.bytes.toLocaleString()} bytes)\n`);
  } catch (err) {
    console.error('\nABORTING — could not write backup file:', err.message);
    process.exit(1);
  }

  // Step 3: Analyze the 5 target collections
  const summaryRows = [];
  const allErrors = [];
  let totalPlanned = 0;

  for (const name of TARGET_COLLECTIONS) {
    const docs = snapshotsByCollection[name] || [];
    const { toUpdate, alreadyHasCompanyCode, emptyOrNullWarnings } = analyzeCollection(docs);
    totalPlanned += toUpdate.length;

    if (emptyOrNullWarnings.length > 0) {
      console.warn(
        `WARNING [${name}]: ${emptyOrNullWarnings.length} doc(s) have null/empty companyCode and were SKIPPED: ` +
        emptyOrNullWarnings.slice(0, 10).join(', ') +
        (emptyOrNullWarnings.length > 10 ? ', ...' : '')
      );
    }

    if (!apply) {
      console.log(
        `[DRY RUN] ${name}: ${toUpdate.length} doc(s) missing companyCode would get companyCode: "${DEFAULT_COMPANY_CODE}" ` +
        `(${alreadyHasCompanyCode} already set, ${emptyOrNullWarnings.length} null/empty skipped).`
      );
      summaryRows.push({
        name,
        total: docs.length,
        actionCount: toUpdate.length,
        skipped: alreadyHasCompanyCode,
        warnNull: emptyOrNullWarnings.length,
        failed: 0,
      });
    } else if (toUpdate.length === 0) {
      console.log(`[APPLY] ${name}: nothing to update (all docs already have companyCode or were skipped).`);
      summaryRows.push({
        name,
        total: docs.length,
        actionCount: 0,
        skipped: alreadyHasCompanyCode,
        warnNull: emptyOrNullWarnings.length,
        failed: 0,
      });
    } else {
      console.log(`[APPLY] ${name}: adding companyCode: "${DEFAULT_COMPANY_CODE}" to ${toUpdate.length} doc(s)...`);
      const res = await applyUpdatesForCollection(db, name, toUpdate);
      allErrors.push(...res.errors);
      summaryRows.push({
        name,
        total: docs.length,
        actionCount: res.updated,
        skipped: alreadyHasCompanyCode + res.skippedConcurrently,
        warnNull: emptyOrNullWarnings.length,
        failed: res.failed,
      });
    }
  }

  printSummary(modeLabel, backupInfo, summaryRows);

  if (!apply) {
    console.log(
      totalPlanned > 0
        ? 'Dry run complete. NO documents were changed.\nDownload the backup file first, then run:\n  node backfill-company-code.js --apply'
        : 'Dry run complete. All documents already have companyCode — nothing needs to be updated.'
    );
  } else if (allErrors.length > 0) {
    console.error(`Completed with ${allErrors.length} error(s). Review the messages above; it is safe to re-run --apply.`);
    process.exit(1);
  } else {
    console.log('Done! All missing companyCode fields have been added. It is safe to publish the new firestore.rules now.');
  }
}

main().catch((err) => {
  console.error('\nUnexpected error:', err);
  process.exit(1);
});
