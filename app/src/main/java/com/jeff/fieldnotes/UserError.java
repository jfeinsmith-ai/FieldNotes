package com.jeff.fieldnotes;

import java.io.IOException;

/** A failure whose message is written for the user and is shown as is, such as a rejected API key. */
class UserError extends IOException {
    UserError(String message) {
        super(message);
    }
}
