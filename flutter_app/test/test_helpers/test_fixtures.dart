import 'dart:convert';
import 'dart:typed_data';
import 'dart:ui';

import 'package:flutter_test/flutter_test.dart';
import 'package:http/http.dart' as http;
import 'package:http/testing.dart';
import 'package:shared_preferences/shared_preferences.dart';

/// Encodes a JSON map into UTF-8 bytes with application/json header for [MockClient].
http.Response jsonResponse(
  Object body, {
  int statusCode = 200,
  Map<String, String> headers = const <String, String>{},
}) {
  final Map<String, String> mergedHeaders = <String, String>{
    'content-type': 'application/json; charset=utf-8',
    ...headers,
  };
  return http.Response.bytes(utf8.encode(jsonEncode(body)), statusCode, headers: mergedHeaders);
}

/// Builds a standard authenticated resident session JSON payload.
Map<String, Object?> sampleResidentSession({String mode = 'LIGHT', int? themeHue}) =>
    <String, Object?>{
      'accountId': 1,
      'username': 'campus_resident',
      'displayName': '李沐阳',
      'role': 'RESIDENT',
      'communityId': 1,
      'communityName': '江南大学',
      'avatarId': 'initial',
      'phone': '13800138000',
      'email': 'resident@example.com',
      'appearanceMode': mode,
      'themeHue': themeHue,
    };

/// Minimal valid 1x1 PNG bytes for testing multipart repair submissions and custom backgrounds.
final Uint8List kTinyPngBytes = Uint8List.fromList(const <int>[
  0x89,
  0x50,
  0x4E,
  0x47,
  0x0D,
  0x0A,
  0x1A,
  0x0A,
  0x00,
  0x00,
  0x00,
  0x0D,
  0x49,
  0x48,
  0x44,
  0x52,
  0x00,
  0x00,
  0x00,
  0x01,
  0x00,
  0x00,
  0x00,
  0x01,
  0x08,
  0x06,
  0x00,
  0x00,
  0x00,
  0x1F,
  0x15,
  0xC4,
  0x89,
  0x00,
  0x00,
  0x00,
  0x0A,
  0x49,
  0x44,
  0x41,
  0x54,
  0x78,
  0x9C,
  0x63,
  0x00,
  0x01,
  0x00,
  0x00,
  0x05,
  0x00,
  0x01,
  0x0D,
  0x0A,
  0x2D,
  0xB4,
  0x00,
  0x00,
  0x00,
  0x00,
  0x49,
  0x45,
  0x4E,
  0x44,
  0xAE,
  0x42,
  0x60,
  0x82,
]);

/// Builds a standard authenticated administrator session JSON payload.
Map<String, Object?> sampleAdminSession({String mode = 'LIGHT', int? themeHue}) =>
    <String, Object?>{
      'accountId': 2,
      'username': 'campus_admin',
      'displayName': '陈管理',
      'role': 'ADMIN',
      'communityId': 1,
      'communityName': '江南大学',
      'avatarId': 'initial',
      'phone': '13900139000',
      'email': 'admin@example.com',
      'appearanceMode': mode,
      'themeHue': themeHue,
    };

/// Configures an offline mock HTTP client responding to portal mobile API endpoints.
MockClient createPortalMockClient({
  void Function(http.BaseRequest request)? onRequest,
  bool failNextRepairPost = false,
  bool adminSession = false,
}) {
  bool mealConfirmed = false;
  bool shouldFail = failNextRepairPost;
  return MockClient((http.Request request) async {
    onRequest?.call(request);
    final String path = request.url.path;
    if (path == '/api/mobile/v1/csrf') {
      return jsonResponse(<String, Object?>{'header': 'X-CSRF-TOKEN', 'token': 'tok-123'});
    }
    if (path == '/api/mobile/v1/login' && request.method == 'POST') {
      return jsonResponse(
        <String, Object?>{'ok': true},
        headers: const <String, String>{'set-cookie': 'JSESSIONID=sid-abc; Path=/; HttpOnly'},
      );
    }
    if (path == '/api/mobile/v1/session') {
      if (!(request.headers['Cookie'] ?? '').contains('JSESSIONID=sid-abc')) {
        return jsonResponse(<String, Object?>{
          'code': 'SESSION_EXPIRED',
          'message': '登录已失效',
        }, statusCode: 401);
      }
      return jsonResponse(adminSession ? sampleAdminSession() : sampleResidentSession());
    }
    if (path == '/api/mobile/v1/messages/unread') {
      return jsonResponse(<String, Object?>{'unreadCount': 2});
    }
    if (path == '/api/mobile/v1/workbench' || path.startsWith('/api/mobile/v1/workspaces/')) {
      return jsonResponse(<String, Object?>{
        'groups': <Map<String, Object?>>[
          <String, Object?>{
            'label': '待办事务',
            'items': <Map<String, Object?>>[
              <String, Object?>{
                'label': '公共报修处理',
                'target': '/resident/repairs',
                'href': '/resident/repairs',
                'count': 1,
                'context': '今日',
                'risk': false,
              },
            ],
          },
        ],
        'upcoming': <Map<String, Object?>>[
          <String, Object?>{
            'title': '本周助餐配送',
            'context': '明天 11:30',
            'href': '/resident/meals/orders',
          },
        ],
        'incidents': <Map<String, Object?>>[
          <String, Object?>{'id': 9, 'title': '水费读数复核', 'context': '跟进中', 'href': '/incidents/9'},
        ],
        'history': <Map<String, Object?>>[
          <String, Object?>{
            'title': '已提交路灯报修',
            'context': '已完成',
            'href': '/resident/repairs',
            'at': '2026-11-27',
          },
        ],
      });
    }
    if (path == '/api/mobile/v1/square/posts') {
      return jsonResponse(<String, Object?>{
        'categories': <String>['邻里交流', '社区互助'],
        'posts': <Map<String, Object?>>[
          <String, Object?>{
            'id': 31,
            'title': '周末广场跳蚤市场公告',
            'category': '邻里交流',
            'excerpt': '本周六上午 9 点在中心广场举办。',
            'author': '张阿姨',
            'authorId': 11,
            'authorAvatarId': 'mountain',
            'createdAt': '2026-11-27 10:00',
            'votes': 5,
            'replyCount': 2,
          },
          <String, Object?>{
            'id': 32,
            'title': '寻找丢失的小猫',
            'category': '社区互助',
            'excerpt': '橘白相间，昨晚走失。',
            'author': '陈同学',
            'authorId': 12,
            'authorAvatarId': 'upload-11111111-1111-1111-1111-111111111111',
            'createdAt': '2026-11-27 12:30',
            'votes': 3,
            'replyCount': 1,
          },
        ],
      });
    }
    if (path.startsWith('/api/mobile/v1/square/avatars/')) {
      return http.Response.bytes(
        kTinyPngBytes,
        200,
        headers: const <String, String>{'content-type': 'image/png'},
      );
    }
    if (path == '/api/mobile/v1/meals') {
      return jsonResponse(<String, Object?>{
        'restaurants': <Map<String, Object?>>[
          <String, Object?>{'id': 1, 'name': '江南长者食堂', 'address': '江南苑北门 1 号'},
        ],
        'diners': <Map<String, Object?>>[
          <String, Object?>{'id': 1, 'name': '李沐阳'},
        ],
        'accountName': '李沐阳',
        'accountPhone': '13800138000',
      });
    }
    if (path == '/api/mobile/v1/meals/diners/1') {
      return jsonResponse(<String, Object?>{
        'id': 1,
        'name': '李沐阳',
        'address': '江南苑 1 栋 101',
        'contact': '13800138000',
        'preferences': '少油少盐',
        'restrictions': '',
      });
    }
    if (path == '/api/mobile/v1/meals/restaurants/1/menu') {
      return jsonResponse(<String, Object?>{
        'restaurant': <String, Object?>{'id': 1, 'name': '江南长者食堂', 'address': '江南苑北门 1 号'},
        'selectedSlot': 10,
        'similarBooking': false,
        'slots': <Map<String, Object?>>[
          <String, Object?>{'id': 10, 'time': '2026-11-29 11:30–13:00', 'timing': 'IMMEDIATE'},
        ],
        'dishes': <Map<String, Object?>>[
          <String, Object?>{
            'id': 5,
            'name': '清蒸鲈鱼套餐',
            'description': '含时蔬与杂粮饭',
            'ingredients': '鲈鱼、西兰花、糙米',
            'hasPhoto': false,
            'hasProof': true,
            'proofNote': '当日晨检合格，来源江南农贸市场',
            'soldOut': false,
            'unavailable': null,
            'remaining': 6,
            'options': <Map<String, Object?>>[
              <String, Object?>{
                'id': 501,
                'portion': '标准份',
                'texture': '软食',
                'price': '18.00',
                'supply': '可订',
                'available': true,
              },
              <String, Object?>{
                'id': 502,
                'portion': '大份',
                'texture': '常规',
                'price': '22.00',
                'supply': '已停供',
                'available': false,
              },
            ],
          },
        ],
      });
    }
    if (path == '/api/mobile/v1/meals/restaurants/1/dishes/5/proof') {
      return http.Response.bytes(
        kTinyPngBytes,
        200,
        headers: const <String, String>{'content-type': 'image/png'},
      );
    }
    if (path == '/api/mobile/v1/meals/restaurants/1/review' && request.method == 'POST') {
      return jsonResponse(<String, Object?>{
        'token': 'quote-tok-1',
        'restaurant': '江南长者食堂',
        'diner': '李沐阳',
        'time': '2026-11-29 11:30–13:00',
        'modeLabel': '到店取餐',
        'timingLabel': '即时取餐',
        'address': '江南苑北门 1 号',
        'contact': '李沐阳',
        'phone': '13800138000',
        'preferences': '少油少盐',
        'restrictions': '',
        'similarBooking': false,
        'total': '18.00',
        'lines': <Map<String, Object?>>[
          <String, Object?>{
            'dishName': '清蒸鲈鱼套餐',
            'ingredients': '鲈鱼、西兰花、糙米',
            'portion': '标准份',
            'texture': '软食',
            'unitPrice': '18.00',
            'quantity': 1,
            'total': '18.00',
          },
        ],
      });
    }
    if (path == '/api/mobile/v1/meals/reserve' && request.method == 'POST') {
      return jsonResponse(<String, Object?>{'id': 101, 'canView': true}, statusCode: 201);
    }
    if (path == '/api/mobile/v1/meals/orders') {
      return jsonResponse(<String, Object?>{
        'page': 1,
        'lastPage': 1,
        'entries': <Map<String, Object?>>[
          <String, Object?>{
            'id': 101,
            'name': '江南长者食堂',
            'modeLabel': '到店取餐',
            'statusLabel': mealConfirmed ? '已完成' : '待确认收餐',
            'time': '2026-11-29 11:30–13:00',
            'dishes': '清蒸鲈鱼套餐 ×1',
            'canConfirm': !mealConfirmed,
          },
        ],
      });
    }
    if (path == '/api/mobile/v1/meals/orders/101') {
      return jsonResponse(<String, Object?>{
        'id': 101,
        'restaurant': '江南长者食堂',
        'time': '2026-11-29 11:30–13:00',
        'modeLabel': '到店取餐',
        'timingLabel': '即时取餐',
        'statusLabel': mealConfirmed ? '已完成' : '待确认收餐',
        'diner': '李沐阳',
        'preferences': '少油少盐',
        'restrictions': '',
        'address': '江南苑北门 1 号',
        'contact': '李沐阳',
        'phone': '13800138000',
        'total': '18.00',
        'canConfirm': !mealConfirmed,
        'lines': <Map<String, Object?>>[
          <String, Object?>{
            'dishName': '清蒸鲈鱼套餐',
            'ingredients': '鲈鱼、西兰花、糙米',
            'portion': '标准份',
            'texture': '软食',
            'unitPrice': '18.00',
            'quantity': 1,
            'total': '18.00',
          },
        ],
        'events': <Map<String, Object?>>[
          <String, Object?>{
            'statusLabel': mealConfirmed ? '已完成' : '待确认收餐',
            'operator': mealConfirmed ? '李沐阳' : '餐厅管理员',
            'note': mealConfirmed ? '居民确认已收餐。' : '备餐完成等待取餐。',
            'occurredAt': '2026-11-28T15:30:00+08:00',
          },
        ],
      });
    }
    if (path == '/api/mobile/v1/meals/orders/101/confirm' && request.method == 'POST') {
      mealConfirmed = true;
      return http.Response('', 204);
    }
    if (path == '/api/mobile/v1/bills/options') {
      return jsonResponse(<String, Object?>{
        'kinds': <Map<String, Object?>>[
          <String, Object?>{'id': 'WATER', 'label': '水费'},
        ],
        'statuses': <Map<String, Object?>>[
          <String, Object?>{'id': 'PENDING', 'label': '待缴费'},
        ],
      });
    }
    if (path == '/api/mobile/v1/bills') {
      return jsonResponse(<String, Object?>{
        'lastPage': 1,
        'entries': <Map<String, Object?>>[
          <String, Object?>{
            'kindLabel': '水费',
            'statusLabel': '待缴费',
            'bill': <String, Object?>{
              'id': 88,
              'accountNumber': 'W-202601',
              'amountDue': '42.50',
              'periodStart': '2026-10-01',
              'periodEnd': '2026-10-31',
              'versionNo': 1,
            },
          },
        ],
      });
    }
    if (path == '/api/mobile/v1/calendar') {
      final String requestedMonth = request.url.queryParameters['month'] ?? '2026-11';
      if (requestedMonth == '2026-12') {
        return jsonResponse(<String, Object?>{
          'month': '2026-12',
          'today': '2026-11-28',
          'date': '2026-12-01',
          'previous': '2026-11',
          'next': '2027-01',
          'count': 1,
          'days': <Map<String, Object?>>[
            <String, Object?>{
              'date': '2026-12-01',
              'inMonth': true,
              'entries': <Map<String, Object?>>[
                <String, Object?>{
                  'id': 18,
                  'category': 'MEMO',
                  'categoryLabel': '家庭备忘',
                  'title': '十二月物业缴费',
                  'timeLabel': '09:00',
                  'statusLabel': '备忘',
                },
              ],
            },
          ],
        });
      }
      return jsonResponse(<String, Object?>{
        'month': '2026-11',
        'today': '2026-11-28',
        'date': '2026-11-28',
        'previous': '2026-10',
        'next': '2026-12',
        'count': 1,
        'days': <Map<String, Object?>>[
          <String, Object?>{
            'date': '2026-11-28',
            'inMonth': true,
            'entries': <Map<String, Object?>>[
              <String, Object?>{
                'id': 7,
                'category': 'MEMO',
                'categoryLabel': '家庭备忘',
                'title': '交电费',
                'timeLabel': '10:00',
                'statusLabel': '备忘',
              },
            ],
          },
        ],
      });
    }
    if (path == '/api/mobile/v1/admin/bills/options') {
      return jsonResponse(<String, Object?>{
        'accounts': <Map<String, Object?>>[
          <String, Object?>{'id': 1, 'kindLabel': '水费', 'accountNumber': 'W-202601'},
        ],
      });
    }
    if (path == '/api/mobile/v1/admin/bills') {
      return jsonResponse(<String, Object?>{
        'entries': <Map<String, Object?>>[
          <String, Object?>{
            'id': 88,
            'kindLabel': '水费',
            'statusLabel': '待缴费',
            'accountNumber': 'W-202601',
            'amount': '42.50',
          },
        ],
      });
    }
    if (path == '/api/mobile/v1/admin/incidents') {
      return jsonResponse(<String, Object?>{
        'incidents': <Map<String, Object?>>[
          <String, Object?>{
            'id': 12,
            'categoryLabel': '水电争议',
            'statusLabel': '待处理',
            'description': '居民反馈抄表读数异常',
          },
        ],
      });
    }
    if (path == '/api/mobile/v1/repairs/bookings/options') {
      return jsonResponse(<String, Object?>{
        'today': '2026-11-28',
        'subjects': <Object?>[],
        'checkFee': '30.00',
      });
    }
    if (path == '/api/mobile/v1/repairs' && request.method == 'POST') {
      if (shouldFail) {
        shouldFail = false;
        return jsonResponse(<String, Object?>{'message': 'gateway timeout'}, statusCode: 504);
      }
      return jsonResponse(<String, Object?>{'id': 42, 'status': 'SUBMITTED'}, statusCode: 201);
    }
    if (path == '/account/appearance') {
      return http.Response('', 204);
    }
    return jsonResponse(<String, Object?>{'entries': <Object?>[]});
  });
}

/// Resets mock preferences cleanly in tests.
void resetMockPreferences([Map<String, Object> values = const <String, Object>{}]) {
  SharedPreferences.setMockInitialValues(values);
}

/// Configures a deterministic test viewport size with automatic teardown reset.
void useTestViewport(WidgetTester tester, Size size) {
  tester.view.physicalSize = size;
  tester.view.devicePixelRatio = 1.0;
  addTearDown(() {
    tester.view.resetPhysicalSize();
    tester.view.resetDevicePixelRatio();
  });
}
