# Xavia Calling SDK for Android

A production-ready Kotlin Android SDK for WebRTC-based voice and video calling with multi-participant support. This SDK provides complete WebRTC signaling, peer connection management, and media stream handling.

## Overview

The Xavia Calling SDK is a service-only library that integrates with your Android application to enable real-time audio and video calling capabilities. It handles:

- **WebRTC Signaling**: Socket.io-based signaling with backend
- **Peer Connection Management**: Automatic creation and management of peer connections
- **Media Streaming**: Local and remote audio/video stream handling
- **Multi-Participant Support**: Group calling with multiple participants
- **Call Invitation System**: Send, accept, and reject call invitations
- **Audio/Video Controls**: Toggle audio and video tracks on demand

## Requirements

- **Android API Level**: 23 (Android 6.0) and above
- **Kotlin**: 1.9.20+
- **Java**: Version 11+
- **Gradle**: 7.5+

## Installation

### Step 1: Add the SDK Module to Your Project

1. Copy the SDK module to your project's directory structure:
   ```
   your-project/
   ├── app/
   └── xavia-calling-sdk/
       ├── src/
       ├── build.gradle
       └── ...
   ```

2. Add the module to your project's `settings.gradle`:
   ```gradle
   include ':xavia-calling-sdk'
   ```

### Step 2: Add SDK as Dependency

In your app's `build.gradle`, add the SDK dependency:

```gradle
dependencies {
    // ... other dependencies
    implementation project(':xavia-calling-sdk')
}
```

### Step 3: Add Required Permissions to AndroidManifest.xml

Add these permissions to your app's `AndroidManifest.xml`:

```xml
<uses-permission android:name="android.permission.INTERNET" />
<uses-permission android:name="android.permission.CAMERA" />
<uses-permission android:name="android.permission.RECORD_AUDIO" />
<uses-permission android:name="android.permission.MODIFY_AUDIO_SETTINGS" />
<uses-permission android:name="android.permission.ACCESS_NETWORK_STATE" />
```

**Note**: The SDK does NOT handle runtime permissions. Your app must request the CAMERA and RECORD_AUDIO permissions at runtime using Android's standard permission request API.

### Step 4: Implement the Listener Interface

Implement `XaviaCallingListener` in your activity or view model to receive SDK events:

```kotlin
import com.xavia.calling.sdk.XaviaCallingListener
import org.webrtc.MediaStream

class MyCallActivity : AppCompatActivity(), XaviaCallingListener {
    
    override fun onConnectionChange(connected: Boolean) {
        Log.d("CallActivity", "Connection changed: $connected")
    }

    override fun onLocalStream(stream: MediaStream) {
        Log.d("CallActivity", "Local stream ready")
        // Render local video
    }

    override fun onRemoteStream(participantId: String, stream: MediaStream) {
        Log.d("CallActivity", "Remote stream from: $participantId")
        // Render remote video
    }

    override fun onRemoteStreamRemoved(participantId: String) {
        Log.d("CallActivity", "Remote stream removed: $participantId")
    }

    override fun onOnlineUsers(users: List<Map<String, Any>>) {
        Log.d("CallActivity", "Online users: ${users.size}")
    }

    override fun onIncomingCall(callData: Map<String, Any>) {
        val callerId = callData["callerId"]
        val callerName = callData["callerName"]
        Log.d("CallActivity", "Incoming call from: $callerName")
    }

    override fun onCallAccepted(callData: Map<String, Any>) {
        Log.d("CallActivity", "Call accepted")
    }

    override fun onCallRejected(callData: Map<String, Any>) {
        Log.d("CallActivity", "Call rejected")
    }

    override fun onParticipantJoined(participantData: Map<String, Any>) {
        val participantId = participantData["participantId"]
        val userName = participantData["userName"]
        Log.d("CallActivity", "Participant joined: $userName")
    }

    override fun onParticipantLeft(participantData: Map<String, Any>) {
        val participantId = participantData["participantId"]
        Log.d("CallActivity", "Participant left: $participantId")
    }

    override fun onError(errorMessage: String) {
        Log.e("CallActivity", "Error: $errorMessage")
    }
}
```

## Usage Examples

### Initialize the SDK

```kotlin
import com.xavia.calling.sdk.XaviaCallingService

class MyCallActivity : AppCompatActivity(), XaviaCallingListener {
    
    private val callingService = XaviaCallingService.getInstance()
    
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        
        // Set the listener
        callingService.listener = this
        
        // Connect to the backend server
        callingService.connect(
            context = this,
            serverUrl = "https://your-backend.com",
            userId = "user123",
            userName = "John Doe"
        ).onSuccess {
            Log.d("CallActivity", "Connected to server")
        }.onFailure { error ->
            Log.e("CallActivity", "Connection failed: ${error.message}")
        }
    }
}
```

### Create a New Call

```kotlin
// Create a video call
callingService.createCall(
    callType = "video",
    isGroup = true,
    maxParticipants = 50
).onSuccess { response ->
    val callId = response["callId"] as? String
    Log.d("CallActivity", "Call created: $callId")
    
    // Send invitation to specific user
    callingService.sendCallInvitation(
        targetUserId = "recipient-id",
        callId = callId!!,
        callType = "video"
    ).onSuccess {
        Log.d("CallActivity", "Invitation sent")
    }
}.onFailure { error ->
    Log.e("CallActivity", "Failed to create call: ${error.message}")
}
```

### Join an Existing Call

```kotlin
callingService.joinCall(callId = "call-id-123")
    .onSuccess { response ->
        Log.d("CallActivity", "Joined call successfully")
    }
    .onFailure { error ->
        Log.e("CallActivity", "Failed to join call: ${error.message}")
    }
```

### Handle Incoming Calls

```kotlin
override fun onIncomingCall(callData: Map<String, Any>) {
    val callId = callData["callId"] as? String ?: return
    val callerId = callData["callerId"] as? String ?: return
    val callerName = callData["callerName"] as? String ?: ""
    
    // Show incoming call UI
    showIncomingCallDialog(callerName)
}

fun acceptIncomingCall(callId: String, callerId: String) {
    // Accept the call
    callingService.acceptCall(callId, callerId)
    
    // Join the call
    callingService.joinCall(callId)
        .onSuccess {
            Log.d("CallActivity", "Joined call")
        }
}

fun rejectIncomingCall(callId: String, callerId: String) {
    callingService.rejectCall(callId, callerId)
}
```

### Control Audio and Video

```kotlin
// Toggle audio on/off
callingService.toggleAudio(enabled = true)

// Toggle video on/off
callingService.toggleVideo(enabled = false)
```

### Leave a Call

```kotlin
callingService.leaveCall()
```

### Disconnect from Server

```kotlin
override fun onDestroy() {
    callingService.disconnect()
    super.onDestroy()
}
```

## Complete Example Activity

```kotlin
import android.os.Bundle
import android.util.Log
import androidx.appcompat.app.AppCompatActivity
import com.xavia.calling.sdk.XaviaCallingListener
import com.xavia.calling.sdk.XaviaCallingService
import org.webrtc.MediaStream

class CallActivity : AppCompatActivity(), XaviaCallingListener {
    
    private val service = XaviaCallingService.getInstance()
    
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_call)
        
        // Set listener
        service.listener = this
        
        // Request permissions (implement your permission logic here)
        requestRequiredPermissions()
        
        // Connect to server
        service.connect(
            context = this,
            serverUrl = "https://your-backend.com",
            userId = "current-user-id",
            userName = "Current User"
        ).onSuccess {
            Log.d("CallActivity", "✅ Connected successfully")
        }.onFailure { error ->
            Log.e("CallActivity", "❌ Connection failed: ${error.message}")
        }
    }
    
    fun makeCall(recipientId: String) {
        service.createCall("video", isGroup = false)
            .onSuccess { response ->
                val callId = response["callId"] as? String ?: return@onSuccess
                service.sendCallInvitation(recipientId, callId, "video")
            }
    }
    
    fun joinCall(callId: String) {
        service.joinCall(callId)
            .onSuccess {
                Log.d("CallActivity", "✅ Joined call")
            }
            .onFailure { error ->
                Log.e("CallActivity", "❌ Join failed: ${error.message}")
            }
    }
    
    override fun onConnectionChange(connected: Boolean) {
        Log.d("CallActivity", "Connection: $connected")
    }
    
    override fun onLocalStream(stream: MediaStream) {
        Log.d("CallActivity", "📹 Local stream ready")
        // Render local video here
    }
    
    override fun onRemoteStream(participantId: String, stream: MediaStream) {
        Log.d("CallActivity", "📹 Remote stream from $participantId")
        // Render remote video here
    }
    
    override fun onRemoteStreamRemoved(participantId: String) {
        Log.d("CallActivity", "🚫 Remote stream removed: $participantId")
    }
    
    override fun onOnlineUsers(users: List<Map<String, Any>>) {
        Log.d("CallActivity", "Online users: ${users.size}")
    }
    
    override fun onIncomingCall(callData: Map<String, Any>) {
        Log.d("CallActivity", "📞 Incoming call")
        // Show incoming call UI
    }
    
    override fun onCallAccepted(callData: Map<String, Any>) {
        Log.d("CallActivity", "✅ Call accepted")
    }
    
    override fun onCallRejected(callData: Map<String, Any>) {
        Log.d("CallActivity", "❌ Call rejected")
    }
    
    override fun onParticipantJoined(participantData: Map<String, Any>) {
        Log.d("CallActivity", "👤 Participant joined")
    }
    
    override fun onParticipantLeft(participantData: Map<String, Any>) {
        Log.d("CallActivity", "👋 Participant left")
    }
    
    override fun onError(errorMessage: String) {
        Log.e("CallActivity", "Error: $errorMessage")
    }
    
    override fun onDestroy() {
        service.disconnect()
        super.onDestroy()
    }
    
    private fun requestRequiredPermissions() {
        // Implement Android permission requests for CAMERA and RECORD_AUDIO
        // This example assumes permissions are already granted
    }
}
```

## API Reference

### XaviaCallingService Methods

#### `connect(context: Context, serverUrl: String, userId: String, userName: String): Promise`
Establish connection to the signaling server.

**Parameters:**
- `context` - Android Context
- `serverUrl` - Backend server URL
- `userId` - Unique user identifier
- `userName` - Display name for the user

**Returns:** Promise that resolves when connected

---

#### `createCall(callType: String = "video", isGroup: Boolean = false, maxParticipants: Int = 1000): Promise`
Create a new call.

**Parameters:**
- `callType` - Type of call: "video" or "audio"
- `isGroup` - Whether this is a group call
- `maxParticipants` - Maximum number of participants

**Returns:** Promise with response containing `callId`

---

#### `joinCall(callId: String): Promise`
Join an existing call by ID.

**Parameters:**
- `callId` - The ID of the call to join

**Returns:** Promise that resolves when successfully joined

---

#### `getLocalMedia(constraints: Map<String, Any> = emptyMap()): Promise`
Obtain local audio and video tracks.

**Returns:** Promise with the local MediaStream

---

#### `sendCallInvitation(targetUserId: String, callId: String, callType: String): Promise`
Send a call invitation to another user.

**Parameters:**
- `targetUserId` - ID of the user to invite
- `callId` - ID of the call
- `callType` - Type of call

**Returns:** Promise

---

#### `acceptCall(callId: String, callerId: String)`
Accept an incoming call invitation.

---

#### `rejectCall(callId: String, callerId: String)`
Reject an incoming call invitation.

---

#### `leaveCall()`
Leave the current call and clean up resources.

---

#### `toggleAudio(enabled: Boolean)`
Enable or disable local audio.

---

#### `toggleVideo(enabled: Boolean)`
Enable or disable local video.

---

#### `disconnect()`
Disconnect from the server and clean up all resources.

---

### XaviaCallingListener Interface

All listener methods are required to be implemented:

- `onConnectionChange(connected: Boolean)` - Socket connection state changed
- `onLocalStream(stream: MediaStream)` - Local media stream is ready
- `onRemoteStream(participantId: String, stream: MediaStream)` - Remote stream received
- `onRemoteStreamRemoved(participantId: String)` - Remote stream removed
- `onOnlineUsers(users: List<Map<String, Any>>)` - List of online users
- `onIncomingCall(callData: Map<String, Any>)` - Incoming call invitation received
- `onCallAccepted(callData: Map<String, Any>)` - Call was accepted
- `onCallRejected(callData: Map<String, Any>)` - Call was rejected
- `onParticipantJoined(participantData: Map<String, Any>)` - Participant joined call
- `onParticipantLeft(participantData: Map<String, Any>)` - Participant left call
- `onError(errorMessage: String)` - An error occurred

## Architecture

### Service Singleton Pattern

The SDK exposes a singleton instance of `XaviaCallingService`:

```kotlin
val service = XaviaCallingService.getInstance()
```

This ensures only one instance manages all WebRTC connections throughout the application lifecycle.

### Promise-based API

All async operations return a custom `Promise` object supporting `.onSuccess()` and `.onFailure()` callbacks:

```kotlin
service.createCall()
    .onSuccess { result -> /* handle success */ }
    .onFailure { error -> /* handle error */ }
```

### Event-driven Architecture

Events are delivered through the `XaviaCallingListener` interface, allowing decoupled event handling across your application.

## Technical Details

### WebRTC Implementation

- **Library**: org.webrtc (Google WebRTC Android)
- **Peer Connections**: One per remote participant
- **Media Tracks**: Audio and video tracks managed per connection
- **ICE Candidates**: Automatic gathering and exchange

### Signaling

- **Socket.io Client**: For real-time signaling
- **Events**: Mirror the backend API exactly
- **Message Format**: JSON

### Media Handling

- **Video Capture**: Camera2 API with Hardware Acceleration
- **Audio Processing**: Echo cancellation, noise suppression, auto gain control
- **Resolutions**: 1280x720 @ 30fps (configurable)

## Limitations

- **No UI Components**: The SDK is service-only. You must implement all UI in your app.
- **No Permission Handling**: Your app is responsible for requesting CAMERA and RECORD_AUDIO permissions.
- **No Persistence**: All state is in-memory. Reconnection requires re-initialization.

## Troubleshooting

### No audio/video transmitted
- Ensure CAMERA and RECORD_AUDIO permissions are granted
- Check that `getLocalMedia()` completed successfully
- Verify network connectivity

### Peer connection failed
- Check ICE server configuration
- Verify backend signaling server is reachable
- Check firewall/NAT traversal

### Socket connection issues
- Verify server URL is correct
- Check internet connectivity
- Review backend server logs

## Version History

- **1.0.0** - Initial release with multi-participant video calling support

## License

Proprietary - Xavia Inc.

## Support

For issues and support, contact: contact@xaviasolutions.com

## Developed by
www.xaviasolutions.com
