# Tealium Library for Java

[![License](https://img.shields.io/badge/license-Proprietary-blue.svg?style=flat
            )](https://github.com/Tealium/tealium-java/blob/master/LICENSE.txt)
[![Language](https://img.shields.io/badge/language-Java-orange.svg?style=flat
             )](http://www.oracle.com/technetwork/java/javase/overview/index.html)

This mobile library leverages the power of Tealium's [AudienceStream™](http://tealium.com/products/audiencestream/) making them natively available to Java applications.

Please contact your Account Manager first to verify yours agreement(s) for licensed products.

### What is Audience Stream ?

Tealium AudienceStream™ is the leading omnichannel customer segmentation and action engine, combining robust audience management and profile enrichment capabilities with the ability to take immediate, relevant action.

AudienceStream™ allows you to create a unified view of your customers, correlating data across every customer touchpoint, and then leverage that comprehensive customer profile across your entire digital marketing stack.

## How To Get Started

* Check out the [Getting Started](https://docs.tealium.com/platforms/java/install/) guide for a step by step walkthrough of adding Tealium to an existing project.  
* There are many other useful articles at the [Tealium Learning Community](https://community.tealiumiq.com).

## Usage notes

### Sending is synchronous, with no retry

`track` sends the event on the calling thread and returns once the request finishes or fails. The result is passed to the `DispatchCallback` before `track` returns. The SDK doesn't queue events or retry them. A failed send isn't always an undelivered one: if the read timeout expires after the request was sent, Collect may already have accepted the event, so retrying it can create a duplicate.

### Timeouts

```java
Tealium tealium = new Tealium.Builder("account", "profile")
        .setEnvironment("prod")
        .setTimeout(30000)          // read timeout, in milliseconds
        .setConnectTimeout(10000)   // connect timeout, in milliseconds
        .build();
```

- `setTimeout` sets the **read timeout**, which is 5000 ms by default. It limits how long each read waits for data, not the whole request. If the response status and headers don't arrive within it, the send fails with `Could not get response from server`, and the event may or may not have been received. A timeout while reading the response body doesn't change the result.
- High-volume senders, and callers who see `Could not get response from server` under load, should raise it, for example to `setTimeout(30000)`. Keep it under 60 s.
- A longer timeout holds the calling thread for longer, so plan for more parallel workers.
- `setConnectTimeout` sets the **connect timeout**, which is unset by default. When it's unset, the JVM's `-Dsun.net.client.defaultConnectTimeout` system property applies, and without that property the operating system's limit applies (often more than a minute). We recommend setting it, for example to `setConnectTimeout(10000)`.
- Both setters throw `IllegalArgumentException` for values of zero or less.

### Visitor ID

The SDK doesn't generate a visitor ID. Set `tealium_visitor_id` on every event.

### Thread safety

The SDK isn't thread-safe. Don't share a `Tealium` instance between threads without synchronizing access to it.

## Contact Us

* If you have **code questions** or have experienced **errors** please post an issue in the [issues page](../../issues)
* If you have **general questions** or want to network with other users please visit the [Tealium Learning Community](https://community.tealiumiq.com)
* If you have **account specific questions** please contact your Tealium account manager

## Building from source

Building requires JDK 17+; the library itself is compiled to Java 8 bytecode. Tests run against a local mock server and don't need network access.

```bash
./gradlew build                     # build jar and run tests
./gradlew test                      # run tests only
./gradlew publishToMavenLocal       # install into ~/.m2
```

Publishing to the Tealium S3 repository (`./gradlew publish`) needs AWS credentials supplied either as Gradle properties, e.g. in `~/.gradle/gradle.properties`:

```properties
AWS_ACCESS_KEY=...
AWS_SECRET_KEY=...
AWS_SESSION_TOKEN=...
```

or as environment variables of the same name (a Gradle property takes precedence if both are set).

## Releasing

1. Bump `version` in `build.gradle.kts` and add a Change Log entry below.
2. If the AWS session token may have expired, update the `AWS_ACCESS_KEY` / `AWS_SECRET_KEY` / `AWS_SESSION_TOKEN` repository secrets.
3. Publish a GitHub release with a tag equal to the version (e.g. `1.5.0`). This triggers the "Publish Release" workflow, which verifies the tag matches the project version before publishing.
4. If the run fails because the credentials went stale, update the secrets, then start a new run with "Run workflow" (workflow_dispatch) on `master` (this works as long as `master` hasn't moved past the release tag). If it has, dispatch from the tag instead:

   ```bash
   gh workflow run publish-release.yml --ref 1.5.0
   ```

   Don't use "Re-run jobs" on the failed run: it may not pick up the updated secrets.

## Change Log

- 1.5.0 Connection handling, Java 8 minimum and config keys
    - Upgrade notes (changes that can affect existing callers):
        - Java 8 is now the minimum. Java 7 is no longer supported.
        - `setTimeout` and the new `setConnectTimeout` throw `IllegalArgumentException` for values of zero or less.
        - Any 2xx response now counts as success, unless it has an `x-error` header.
        - The error string passed to `DispatchCallback.dispatchComplete` has a new format:
            - HTTP errors: `com.tealium.FailedRequestException: Response code 500; x-error: <x-error header>; body: <first 256 characters of the body>`. The `x-error` and `body` parts appear only when the response has them.
            - Connection errors now include the cause, for example `com.tealium.FailedConnectionException: Could not get response from server: java.net.SocketTimeoutException: Read timed out`.
        - `tealium_account`, `tealium_profile`, `tealium_environment`, `tealium_datasource`, `tealium_library_name` and `tealium_library_version` now come from the `Builder` on every track, instead of from values saved by an earlier run. `tealium_environment` and `tealium_datasource` are left out when they aren't configured. Values saved under these names with `addPersistentData` are overwritten at track time, though event data passed to `track` still overrides them. The saved file isn't changed.
    - New `Builder.setConnectTimeout`, unset by default. See [Timeouts](#timeouts).
    - The `setTimeout` read timeout still defaults to 5000 ms. Its Javadoc now explains that it applies to each read, not the whole request.
    - Connections are reused across sends instead of being closed after each one, and connections are no longer left open after HTTP errors.
    - A POST is never sent twice: the SDK doesn't follow redirects or replay the request body.
    - `tealium_library_version` now reports the real version (1.4.0 sent `1.3.2`).
    - jackson-jr upgraded to 2.22.4, which fixes the jackson-core 2.9.0 advisories.
    - Deprecated: `Builder.setCollectDispatcher` and `Builder.setPersistentData`, which take package-private types, and the three `track` overloads that take a `Map` (use the `Udo` overloads).
    - Build moved from Maven to Gradle. The published artifact (`com.tealium:java`) and its repository are unchanged.
    - Sources and Javadoc jars are now published, so IDEs show the SDK's documentation.
- 1.4.0 JDK 9+ Support
    - Removed unnecessary reference to `javax.xml.ws.http.HTTPException` to support newer JDKs without additional dependencies.
- 1.3.2 Persistent Data Deletion
    - `deletePersistentData` method added to the `DataManager` class  
- 1.3.1 Persistent Data 
    - Updated track method to use a copy of Persistent Data to stop event data unexpectedly being stored. 
- 1.3.0 Remove visitor_id and switch to event endpoint
    - "tealium_visitor_id" and "tealium_vid" removed
    - Use the "event" endpoint using the POST method with json
    - Create a Udo data object to represent data instead of the ambiguous Map<String, Object>
    - Update methods to use the Udo data type and deprecate api methods using Map<String, Object> for data.
    - Lots of refactoring and introduction of TDD practices to encourage more maintainable code in the library.
- 1.2.0 Add Datasource
	- New variable added:
		- tealium_datasource
	- Persistent file name changed to account.profile.data - NOTE: if upgrading from prior version, file no longer accessible.
	- Bug fix for unit test
- 1.1.0 API Update
    - New variable added:
        - tealium_event_type
    - track(type, title, data, completion) added as new primary track method, types avail:
        - activity
        - conversion
        - derived
        - interaction
        - view
    - DispatchCallback update to return info dictionary instead of just encodedUrl -> ( boolean, map<String, Object>, error) that 
    - Removal of convenience retry track(string, callBack)
- 1.0.1 Bug Fix
    - LogLevel enum converted to public API 
- 1.0.0 Initial Release
- Tealium universal data sources added for all dispatches:
    - event_name (transitionary - will be deprecated)
    - tealium_account
    - tealium_environment
    - tealium_event
    - tealium_library_name
    - tealium_library_version
    - tealium_profile
    - tealium_random
    - tealium_session_id
    - tealium_timestamp_epoch
    - tealium_visitor_id
    - tealium_vid (legacy support - will be deprecated)

## License

Use of this software is subject to the terms and conditions of the license agreement contained in the file titled "LICENSE.txt".  Please read the license before downloading or using any of the files contained in this repository. By downloading or using any of these files, you are agreeing to be bound by and comply with the license agreement.


---
Copyright (C) 2012-2026, Tealium Inc.
