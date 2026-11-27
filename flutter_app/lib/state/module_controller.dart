import 'package:flutter/foundation.dart';
import 'package:uuid/uuid.dart';

import '../models/portal_models.dart';
import '../services/portal_api_client.dart';

/// Shared list/detail/action coordinator preventing filter grayout and preserving idempotency.
class ModuleController extends ChangeNotifier {
  /// Creates a [ModuleController] tied to an [AppController] API and session-expiry handler.
  ModuleController({required PortalApiClient api, required Future<void> Function() onExpired})
    : _api = api,
      _onExpired = onExpired;

  final PortalApiClient _api;
  final Future<void> Function() _onExpired;
  final Uuid _uuid = const Uuid();

  bool _loading = false;
  bool _saving = false;
  String _error = '';
  String _notice = '';
  String? _pendingSubmissionId;
  bool _unknownSubmitOutcome = false;

  /// Whether a background read/refresh is active (filters stay interactive during reads).
  bool get loading => _loading;

  /// Whether a mutating write operation is currently in flight.
  bool get saving => _saving;

  /// Latest module error message.
  String get error => _error;

  /// Latest module success message.
  String get notice => _notice;

  /// Active idempotency token retained when a submit result is unknown (`NETWORK_ERROR` / `5xx`).
  String? get pendingSubmissionId => _pendingSubmissionId;

  /// Whether the previous submit ended in an unknown outcome and can be safely retried.
  bool get unknownSubmitOutcome => _unknownSubmitOutcome;

  /// Clears feedback banners.
  void clearMessages() {
    _error = '';
    _notice = '';
    notifyListeners();
  }

  /// Executes a read operation without disabling interactive filter controls.
  Future<T?> runRead<T>(Future<T> Function() action) async {
    _loading = true;
    _error = '';
    notifyListeners();
    try {
      return await action();
    } on ApiException catch (failure) {
      if (failure.isSessionExpired) {
        await _onExpired();
      } else {
        _error = failure.message;
      }
      return null;
    } finally {
      _loading = false;
      notifyListeners();
    }
  }

  /// Executes a mutating write operation while guarding against duplicate clicks.
  Future<T?> runWrite<T>(Future<T> Function() action, {String? successNotice}) async {
    if (_saving) {
      return null;
    }
    _saving = true;
    _error = '';
    _notice = '';
    notifyListeners();
    try {
      final T result = await action();
      if (successNotice != null && successNotice.isNotEmpty) {
        _notice = successNotice;
      }
      return result;
    } on ApiException catch (failure) {
      if (failure.isSessionExpired) {
        await _onExpired();
      } else {
        _error = failure.message;
      }
      return null;
    } finally {
      _saving = false;
      notifyListeners();
    }
  }

  /// Submits a public repair with idempotent [submissionId] retention on unknown outcomes.
  Future<int?> submitRepairOrder({
    required String location,
    required String description,
    required Uint8List photoBytes,
  }) async {
    if (_saving) {
      return null;
    }
    final String token = _pendingSubmissionId ?? _uuid.v4();
    _pendingSubmissionId = token;
    _saving = true;
    _error = '';
    _notice = '';
    notifyListeners();
    try {
      final Map<String, Object?> created = await _api.postMultipart(
        path: '/repairs',
        fields: <String, String>{
          'submissionId': token,
          'location': location.trim(),
          'description': description.trim(),
        },
        fileField: 'photo',
        filename: 'repair-photo.jpg',
        fileBytes: photoBytes,
      );
      _pendingSubmissionId = null;
      _unknownSubmitOutcome = false;
      final int orderId = jsonInt(created, 'id', jsonInt(asJsonMap(created['order']), 'id'));
      _notice = orderId > 0 ? '报修工单 #$orderId 已提交。' : '报修已提交。';
      return orderId > 0 ? orderId : null;
    } on ApiException catch (failure) {
      if (failure.isSessionExpired) {
        await _onExpired();
        return null;
      }
      if (failure.isUnknownOutcome) {
        _unknownSubmitOutcome = true;
        _error = '提交结果未知。请先返回并刷新工单列表；如未查到，可回此表单重试同一笔。';
      } else {
        if (failure.statusCode != 409) {
          _pendingSubmissionId = null;
          _unknownSubmitOutcome = false;
        }
        _error = failure.message;
      }
      return null;
    } finally {
      _saving = false;
      notifyListeners();
    }
  }

  /// Discards an unknown-outcome retry token when user explicitly resets the draft.
  void resetRepairToken() {
    _pendingSubmissionId = null;
    _unknownSubmitOutcome = false;
    notifyListeners();
  }
}
