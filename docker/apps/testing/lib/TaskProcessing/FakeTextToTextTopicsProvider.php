<?php

/**
 * SPDX-FileCopyrightText: 2026 Nextcloud Assistant Android contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */

declare(strict_types=1);

namespace OCA\Testing\TaskProcessing;

class FakeTextToTextTopicsProvider extends FakeSimpleTextProvider {
	protected function typeId(): string {
		return \OCP\TaskProcessing\TaskTypes\TextToTextTopics::ID;
	}
}
