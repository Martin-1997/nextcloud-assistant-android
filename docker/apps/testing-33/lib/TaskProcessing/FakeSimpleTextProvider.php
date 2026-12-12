<?php

/**
 * SPDX-FileCopyrightText: 2026 Nextcloud Assistant Android contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 *
 * Added for the Android client test environment: generic fake providers for
 * text task types that the upstream testing app does not cover.
 */

declare(strict_types=1);

namespace OCA\Testing\TaskProcessing;

use OCA\Testing\AppInfo\Application;
use OCP\TaskProcessing\ISynchronousProvider;

abstract class FakeSimpleTextProvider implements ISynchronousProvider {
	abstract protected function typeId(): string;

	public function getId(): string {
		return Application::APP_ID . '-' . str_replace(':', '-', $this->typeId());
	}

	public function getName(): string {
		return 'Fake ' . $this->typeId() . ' provider';
	}

	public function getTaskTypeId(): string {
		return $this->typeId();
	}

	public function getExpectedRuntime(): int {
		return 1;
	}

	public function getInputShapeEnumValues(): array {
		return [];
	}

	public function getInputShapeDefaults(): array {
		return [];
	}

	public function getOptionalInputShape(): array {
		return [];
	}

	public function getOptionalInputShapeEnumValues(): array {
		return [];
	}

	public function getOptionalInputShapeDefaults(): array {
		return [];
	}

	public function getOptionalOutputShape(): array {
		return [];
	}

	public function getOutputShapeEnumValues(): array {
		return [];
	}

	public function getOptionalOutputShapeEnumValues(): array {
		return [];
	}

	public function process(?string $userId, array $input, callable $reportProgress): array {
		$text = is_string($input['input'] ?? null) ? $input['input'] : '';
		return ['output' => 'Fake ' . $this->typeId() . ' result for: ' . $text];
	}
}
