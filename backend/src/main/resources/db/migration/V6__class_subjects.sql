-- One class (class_code) studies many subjects: each row is one class + subject pair.
ALTER TABLE classes DROP CONSTRAINT classes_class_code_key;
CREATE UNIQUE INDEX uq_classes_code_name ON classes (class_code, lower(name));
