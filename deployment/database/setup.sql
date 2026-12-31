-- EduSquirrel table setup for the MySQL of MYSQL_IMAGE in deployment/lib/common.sh, inside an existing empty database.
-- Select the target in your SQL client, or run:
-- mysql --host=HOST --user=USER --password --database=NAME < setup.sql
-- This script never creates or switches databases.

-- Refuse every existing table or view before creating application tables.
-- Run as a normal batch without --force (which intentionally ignores SQL errors).
-- This assertion uses only a temporary table; it leaves no stored routine behind.
CREATE TEMPORARY TABLE `_edusquirrel_setup_guard` (
  `existing_table_count` BIGINT NOT NULL,
  CONSTRAINT `setup_requires_empty_database` CHECK (`existing_table_count` = 0)
);
INSERT INTO `_edusquirrel_setup_guard` (`existing_table_count`)
SELECT COUNT(*) FROM information_schema.tables WHERE table_schema = DATABASE();
DROP TEMPORARY TABLE `_edusquirrel_setup_guard`;

-- BEGIN APPLICATION TABLES
-- Account identity and login codes.
CREATE TABLE `user` (
  `id` VARCHAR(128) NOT NULL PRIMARY KEY,
  `name` VARCHAR(255) NOT NULL,
  `mail` VARCHAR(255) NOT NULL,
  `config` LONGTEXT NOT NULL,
  -- TRUE only once the account proved access to `mail` (logging in with a mailed login code); a mail change resets it.
  `mailVerified` BOOLEAN NOT NULL DEFAULT FALSE,
  -- TRUE once the operator confirmed the account as a teacher, set by hand; a mail change keeps it.
  `teacherVerified` BOOLEAN NOT NULL DEFAULT FALSE,
  UNIQUE KEY `user_mail` (`mail`)
) ENGINE=InnoDB DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_bin;
CREATE TABLE `loginTokens` (
  `userId` VARCHAR(128) NOT NULL PRIMARY KEY,
  `token` VARCHAR(255) NOT NULL,
  `tokenExpires` VARCHAR(40) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
  CONSTRAINT `loginTokens_user` FOREIGN KEY (`userId`) REFERENCES `user` (`id`) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_bin;
-- A learner's permission for a confirmed teacher to read the answers of one workbook (`workbook_id`, the history
-- `scenario_id`). `since` is ISO 8601 UTC text with nine fractional digits.
CREATE TABLE `workbookShare` (
  `studentId` VARCHAR(128) NOT NULL,
  `teacherId` VARCHAR(128) NOT NULL,
  `workbookId` VARCHAR(128) NOT NULL,
  `since` VARCHAR(40) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
  PRIMARY KEY (`studentId`, `teacherId`, `workbookId`),
  KEY `workbookShare_byTeacher` (`teacherId`, `workbookId`),
  CONSTRAINT `workbookShare_student` FOREIGN KEY (`studentId`) REFERENCES `user` (`id`) ON DELETE CASCADE,
  CONSTRAINT `workbookShare_teacher` FOREIGN KEY (`teacherId`) REFERENCES `user` (`id`) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_bin;
INSERT INTO `user` (`id`, `name`, `mail`, `config`)
VALUES ('user-unknown', 'Anonymous', 'info@eva-did.it', '{"syncDestinations":[],"isOnlineAccount":false}');

-- Command and synchronization audit logs.
-- Every stored time is ISO 8601 UTC text with nine fractional digits, e.g. 2026-11-28T12:00:00.123456789Z;
-- MySQL DATETIME holds at most six. A binary collation keeps four-digit years in chronological order.
CREATE TABLE `commandLog` (
  `id` BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
  `timestamp` VARCHAR(40) CHARACTER SET ascii COLLATE ascii_bin NULL,
  `origin` VARCHAR(128) NULL,
  `type` VARCHAR(128) NULL,
  `payload` LONGTEXT NULL,
  `userid` VARCHAR(128) NULL,
  `ipAddress` VARCHAR(45) NULL,
  CONSTRAINT `commandLog_user` FOREIGN KEY (`userid`) REFERENCES `user` (`id`)
) ENGINE=InnoDB DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_bin;
CREATE TABLE `syncedLog` (
  `id` BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
  `timestamp` VARCHAR(40) CHARACTER SET ascii COLLATE ascii_bin NULL,
  `origin` VARCHAR(128) NULL,
  `type` VARCHAR(128) NULL,
  `payload` LONGTEXT NULL,
  `userid` VARCHAR(128) NULL,
  `ipAddress` VARCHAR(45) NULL,
  CONSTRAINT `syncedLog_user` FOREIGN KEY (`userid`) REFERENCES `user` (`id`)
) ENGINE=InnoDB DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_bin;
-- LLM feedback requests, inserted on arrival before the provider is called; the token counts the provider reports
-- are added by an update once the request finished, so they stay NULL for failed or interrupted requests.
-- `userid` is the verified account or Anonymous; `userIdInRequest` is the account the request names, also a local
-- one that has no `user` row, so it is no foreign key.
CREATE TABLE `feedbackLlmLog` (
  `id` BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
  `timestamp` VARCHAR(40) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
  `origin` VARCHAR(128) NULL,
  `type` VARCHAR(128) NULL,
  `payload` LONGTEXT NULL,
  `userid` VARCHAR(128) NOT NULL,
  `ipAddress` VARCHAR(45) NULL,
  `userIdInRequest` VARCHAR(128) NULL,
  `inputTokenForRequest` BIGINT NULL,
  `outputTokenForRequest` BIGINT NULL,
  CONSTRAINT `feedbackLlmLog_user` FOREIGN KEY (`userid`) REFERENCES `user` (`id`)
) ENGINE=InnoDB DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_bin;
-- Submitted sessions (accepted without an account; userid is the verified account or Anonymous).
CREATE TABLE `submissionLog` (
  `id` BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
  `timestamp` VARCHAR(40) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
  `ipAddress` VARCHAR(45) NOT NULL,
  `userid` VARCHAR(128) NOT NULL,
  `sessionDataSerialized` JSON NOT NULL,
  CONSTRAINT `submissionLog_user` FOREIGN KEY (`userid`) REFERENCES `user` (`id`)
) ENGINE=InnoDB DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_bin;

-- Current schemas only. Formats are stable, workbook-independent names, never element IDs.
-- A binary text index supports ranges without rounding nanoseconds to MySQL precision.
CREATE TABLE `sync_context_id` (
  `id` BIGINT UNSIGNED NOT NULL AUTO_INCREMENT PRIMARY KEY,
  `program_id` VARCHAR(128) NOT NULL,
  `scenario_id` VARCHAR(128) NOT NULL,
  `user_id` VARCHAR(128) NOT NULL,
  `variable_id` VARCHAR(255) NOT NULL,
  `format` VARCHAR(128) NOT NULL,
  UNIQUE KEY `sync_context_identity` (`program_id`, `scenario_id`, `user_id`, `variable_id`)
) ENGINE=InnoDB DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_bin;
CREATE TABLE `answer_event` (
  `id` BIGINT UNSIGNED NOT NULL AUTO_INCREMENT PRIMARY KEY,
  `sync_id` BIGINT UNSIGNED NOT NULL,
  `event_id` VARCHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
  `timestamp_nano` VARCHAR(40) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
  `serialized_data` JSON NOT NULL,
  UNIQUE KEY `answer_identity` (`sync_id`, `event_id`),
  KEY `answer_range` (`sync_id`, `timestamp_nano`),
  CONSTRAINT `answer_sync` FOREIGN KEY (`sync_id`) REFERENCES `sync_context_id` (`id`) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_bin;
CREATE TABLE `grading_event` (
  `id` BIGINT UNSIGNED NOT NULL AUTO_INCREMENT PRIMARY KEY,
  `sync_id` BIGINT UNSIGNED NOT NULL,
  `event_id` VARCHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
  `timestamp_nano` VARCHAR(40) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
  `serialized_data` JSON NOT NULL,
  UNIQUE KEY `grading_identity` (`sync_id`, `event_id`),
  KEY `grading_range` (`sync_id`, `timestamp_nano`),
  CONSTRAINT `grading_sync` FOREIGN KEY (`sync_id`) REFERENCES `sync_context_id` (`id`) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_bin;
CREATE TABLE `scaffolding_event` (
  `id` BIGINT UNSIGNED NOT NULL AUTO_INCREMENT PRIMARY KEY,
  `sync_id` BIGINT UNSIGNED NOT NULL,
  `event_id` VARCHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
  `timestamp_nano` VARCHAR(40) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
  `serialized_data` JSON NOT NULL,
  UNIQUE KEY `scaffolding_identity` (`sync_id`, `event_id`),
  KEY `scaffolding_range` (`sync_id`, `timestamp_nano`),
  CONSTRAINT `scaffolding_sync` FOREIGN KEY (`sync_id`) REFERENCES `sync_context_id` (`id`) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_bin;
CREATE TABLE `annotation_event` (
  `id` BIGINT UNSIGNED NOT NULL AUTO_INCREMENT PRIMARY KEY,
  `sync_id` BIGINT UNSIGNED NOT NULL,
  `event_id` VARCHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
  `timestamp_nano` VARCHAR(40) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
  `serialized_data` JSON NOT NULL,
  `annotation_format` VARCHAR(128) NOT NULL,
  UNIQUE KEY `annotation_identity` (`sync_id`, `event_id`),
  KEY `annotation_range` (`sync_id`, `timestamp_nano`),
  KEY `annotation_by_format` (`sync_id`, `annotation_format`),
  CONSTRAINT `annotation_sync` FOREIGN KEY (`sync_id`) REFERENCES `sync_context_id` (`id`) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_bin;
CREATE TABLE `blob_history` (
  `id` BIGINT UNSIGNED NOT NULL AUTO_INCREMENT PRIMARY KEY,
  `program_id` VARCHAR(128) NOT NULL,
  `scenario_id` VARCHAR(128) NOT NULL,
  `user_id` VARCHAR(128) NOT NULL,
  `variable_id` VARCHAR(255) NOT NULL,
  `format` VARCHAR(128) NOT NULL,
  `history_json` JSON NOT NULL,
  UNIQUE KEY `blob_identity` (`program_id`, `scenario_id`, `user_id`, `variable_id`)
) ENGINE=InnoDB DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_bin;
